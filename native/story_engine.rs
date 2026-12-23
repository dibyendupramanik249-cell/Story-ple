//! Zero-dependency pure Rust CPU inference engine for Gemma 4 E2B (`G4R_Q4_1`)
//! and SentencePiece tokenizer (`G4T_SP01`), exposed via a C ABI for Android `arm64-v8a` JNI.
//! Edition: 2021 (std only — no external crates, no llama.cpp, no API calls).
//!
//! Memory design:
//!   - Dense transformer layers: packed symmetric per-row INT4
//!   - Main token embedding (tied LM head): per-row INT8
//!   - Per-Layer Embedding (PLE) table: NEVER loaded into RAM; streamed 1 row per token
//!     straight from disk via Seek + read_exact.
//!   - KV cache: allocated ONLY for non-shared layers, capped to max_ctx (default <= 2048).

use std::collections::HashMap;
use std::ffi::{CStr, c_char, c_void};
use std::fs::File;
use std::io::{self, Read, Seek, SeekFrom};
use std::panic::{catch_unwind, AssertUnwindSafe};
use std::sync::atomic::{AtomicBool, Ordering};
use std::time::Instant;

const MAGIC_MODEL: &[u8; 8] = b"G4R_Q4_1";
const MAGIC_TOK: &[u8; 8] = b"G4T_SP01";
const STOP_TAGS: &[&[u8]] = &[b"<|end|>", b"<end_of_turn>", b"<turn|>"];
const MAX_MOBILE_CTX: usize = 2048;

// ============================================================================
// Binary I/O Helpers
// ============================================================================

fn invalid_data(msg: &str) -> io::Error {
    io::Error::new(io::ErrorKind::InvalidData, msg.to_string())
}

#[inline]
fn read_u16(r: &mut impl Read) -> io::Result<u16> {
    let mut b = [0u8; 2];
    r.read_exact(&mut b)?;
    Ok(u16::from_le_bytes(b))
}

#[inline]
fn read_u32(r: &mut impl Read) -> io::Result<u32> {
    let mut b = [0u8; 4];
    r.read_exact(&mut b)?;
    Ok(u32::from_le_bytes(b))
}

#[inline]
fn read_u64(r: &mut impl Read) -> io::Result<u64> {
    let mut b = [0u8; 8];
    r.read_exact(&mut b)?;
    Ok(u64::from_le_bytes(b))
}

#[inline]
fn read_f32(r: &mut impl Read) -> io::Result<f32> {
    let mut b = [0u8; 4];
    r.read_exact(&mut b)?;
    Ok(f32::from_le_bytes(b))
}

fn read_f32_vec(r: &mut impl Read, n: usize) -> io::Result<Vec<f32>> {
    let byte_len = n
        .checked_mul(4)
        .ok_or_else(|| invalid_data("Float vector byte length overflow"))?;
    let mut raw = vec![0u8; byte_len];
    r.read_exact(&mut raw)?;
    let mut out = Vec::with_capacity(n);
    for ch in raw.chunks_exact(4) {
        out.push(f32::from_le_bytes([ch[0], ch[1], ch[2], ch[3]]));
    }
    Ok(out)
}

// ============================================================================
// Core Math Ops
// ============================================================================

#[inline]
fn gelu_tanh(x: f32) -> f32 {
    // PyTorch approximate='tanh' GELU
    let k = 0.7978845608f32; // sqrt(2 / pi)
    0.5 * x * (1.0 + (k * (x + 0.044715 * x * x * x)).tanh())
}

#[inline]
fn rms_norm_scale(out: &mut [f32], x: &[f32], w: &[f32], eps: f32) {
    let n = x.len();
    let mut ss = 0.0f32;
    for &v in x {
        ss += v * v;
    }
    let inv = 1.0 / (ss / n as f32 + eps).sqrt();
    for i in 0..n {
        out[i] = x[i] * inv * w[i];
    }
}

#[inline]
fn rms_norm_no_scale_inplace(x: &mut [f32], eps: f32) {
    let n = x.len();
    let mut ss = 0.0f32;
    for &v in x.iter() {
        ss += v * v;
    }
    let inv = 1.0 / (ss / n as f32 + eps).sqrt();
    for v in x.iter_mut() {
        *v *= inv;
    }
}

#[inline]
fn rms_norm_scale_inplace(x: &mut [f32], w: &[f32], eps: f32) {
    let n = x.len();
    let mut ss = 0.0f32;
    for &v in x.iter() {
        ss += v * v;
    }
    let inv = 1.0 / (ss / n as f32 + eps).sqrt();
    for i in 0..n {
        x[i] = x[i] * inv * w[i];
    }
}

fn apply_rope(vec: &mut [f32], pos: usize, head_dim: usize, theta: f32, partial_rotary_factor: f32) {
    // Gemma 4 proportional RoPE (p-RoPE):
    //   - Pair indices are split across the FULL head_dim: (i, i + head_dim/2).
    //   - Frequency divisor is FULL head_dim (not rotary_dim).
    //   - Only the first floor(partial_rotary_factor * head_dim / 2) pairs rotate;
    //     remaining pairs have frequency 0 (cos=1, sin=0, unchanged).
    let half_dim = head_dim / 2;
    let rope_angles = ((head_dim as f32) * partial_rotary_factor * 0.5).floor() as usize;
    let rope_angles = rope_angles.min(half_dim);
    if rope_angles == 0 {
        return;
    }
    let pos_f = pos as f32;
    let hd_f = head_dim as f32;
    for i in 0..rope_angles {
        let freq = 1.0 / theta.powf((2 * i) as f32 / hd_f);
        let angle = pos_f * freq;
        let (s, c) = angle.sin_cos();
        let x0 = vec[i];
        let x1 = vec[i + half_dim];
        vec[i] = x0 * c - x1 * s;
        vec[i + half_dim] = x0 * s + x1 * c;
    }
}

// ============================================================================
// Quantized Matrices: Packed Symmetric Per-Row INT4 & Per-Row INT8 Table
// ============================================================================

/// Packed symmetric per-row INT4 matrix [rows, cols].
struct Q4Matrix {
    rows: usize,
    cols: usize,
    row_bytes: usize,
    scales: Vec<f32>,
    data: Vec<u8>,
}

impl Q4Matrix {
    fn byte_size(rows: usize, cols: usize) -> Option<u64> {
        let row_bytes = (cols as u64).checked_add(1)? / 2;
        let scales = (rows as u64).checked_mul(4)?;
        let data = (rows as u64).checked_mul(row_bytes)?;
        scales.checked_add(data)
    }

    fn read(r: &mut impl Read, rows: usize, cols: usize) -> io::Result<Self> {
        let row_bytes = cols
            .checked_add(1)
            .ok_or_else(|| invalid_data("Q4Matrix cols overflow"))?
            / 2;
        let scales = read_f32_vec(r, rows)?;
        let data_len = rows
            .checked_mul(row_bytes)
            .ok_or_else(|| invalid_data("Q4Matrix byte size overflow"))?;
        let mut data = vec![0u8; data_len];
        r.read_exact(&mut data)?;
        Ok(Self {
            rows,
            cols,
            row_bytes,
            scales,
            data,
        })
    }

    fn matvec(&self, out: &mut [f32], x: &[f32], threads: usize) {
        let cols = self.cols;
        let rb = self.row_bytes;
        let n_threads = threads.max(1).min(self.rows.max(1));
        if n_threads == 1 || self.rows < 64 {
            for r in 0..self.rows {
                let row = &self.data[r * rb..(r + 1) * rb];
                let mut acc = 0.0f32;
                let pairs = cols / 2;
                for k in 0..pairs {
                    let b = row[k];
                    let q0 = (b & 0x0F) as i32 - 8;
                    let q1 = ((b >> 4) & 0x0F) as i32 - 8;
                    acc += (q0 as f32) * x[2 * k] + (q1 as f32) * x[2 * k + 1];
                }
                if cols & 1 == 1 {
                    let q0 = (row[pairs] & 0x0F) as i32 - 8;
                    acc += (q0 as f32) * x[cols - 1];
                }
                out[r] = acc * self.scales[r];
            }
            return;
        }

        let chunk = (self.rows + n_threads - 1) / n_threads;
        std::thread::scope(|s| {
            let mut r_start = 0usize;
            for out_slice in out.chunks_mut(chunk) {
                let rows_here = out_slice.len();
                let r_end = r_start + rows_here;
                let data_slice = &self.data[r_start * rb..r_end * rb];
                let scale_slice = &self.scales[r_start..r_end];
                s.spawn(move || {
                    let pairs = cols / 2;
                    for i in 0..rows_here {
                        let row = &data_slice[i * rb..(i + 1) * rb];
                        let mut acc = 0.0f32;
                        for k in 0..pairs {
                            let b = row[k];
                            let q0 = (b & 0x0F) as i32 - 8;
                            let q1 = ((b >> 4) & 0x0F) as i32 - 8;
                            acc += (q0 as f32) * x[2 * k] + (q1 as f32) * x[2 * k + 1];
                        }
                        if cols & 1 == 1 {
                            let q0 = (row[pairs] & 0x0F) as i32 - 8;
                            acc += (q0 as f32) * x[cols - 1];
                        }
                        out_slice[i] = acc * scale_slice[i];
                    }
                });
                r_start = r_end;
            }
        });
    }
}

/// Symmetric per-row INT8 table [rows, cols] (used for tied tok_emb / lm_head).
struct Q8Table {
    rows: usize,
    cols: usize,
    scales: Vec<f32>,
    data: Vec<i8>,
}

impl Q8Table {
    fn byte_size(rows: usize, cols: usize) -> Option<u64> {
        let scales = (rows as u64).checked_mul(4)?;
        let data = (rows as u64).checked_mul(cols as u64)?;
        scales.checked_add(data)
    }

    fn read(r: &mut impl Read, rows: usize, cols: usize) -> io::Result<Self> {
        let scales = read_f32_vec(r, rows)?;
        let data_len = rows
            .checked_mul(cols)
            .ok_or_else(|| invalid_data("Q8Table byte size overflow"))?;
        let mut raw = vec![0u8; data_len];
        r.read_exact(&mut raw)?;
        let data: Vec<i8> = raw.into_iter().map(|b| b as i8).collect();
        Ok(Self {
            rows,
            cols,
            scales,
            data,
        })
    }

    fn embed_into(&self, out: &mut [f32], token_id: usize, embed_scale: f32) {
        let safe_id = token_id.min(self.rows.saturating_sub(1));
        let row = &self.data[safe_id * self.cols..(safe_id + 1) * self.cols];
        let sc = self.scales[safe_id] * embed_scale;
        for i in 0..self.cols {
            out[i] = (row[i] as f32) * sc;
        }
    }

    fn matvec(&self, out: &mut [f32], x: &[f32], threads: usize) {
        let cols = self.cols;
        let n_threads = threads.max(1).min(self.rows.max(1));
        let chunk = (self.rows + n_threads - 1) / n_threads;
        std::thread::scope(|s| {
            let mut r_start = 0usize;
            for out_slice in out.chunks_mut(chunk) {
                let rows_here = out_slice.len();
                let r_end = r_start + rows_here;
                let data_slice = &self.data[r_start * cols..r_end * cols];
                let scale_slice = &self.scales[r_start..r_end];
                s.spawn(move || {
                    for i in 0..rows_here {
                        let row = &data_slice[i * cols..(i + 1) * cols];
                        let mut acc = 0.0f32;
                        for j in 0..cols {
                            acc += (row[j] as f32) * x[j];
                        }
                        out_slice[i] = acc * scale_slice[i];
                    }
                });
                r_start = r_end;
            }
        });
    }
}

// ============================================================================
// Gemma 4 E2B Model Config, Layers & Disk-Streamed PLE (`G4R_Q4_1`)
// ============================================================================

#[derive(Clone, Debug)]
struct LayerMeta {
    is_global: bool,
    is_kv_shared: bool,
    k_eq_v: bool,
    kv_slot: usize,
    n_q_heads: usize,
    n_kv_heads: usize,
    head_dim: usize,
    d_ff: usize,
    rope_theta: f32,
    partial_rotary_factor: f32,
}

struct LayerWeights {
    meta: LayerMeta,
    input_layernorm: Vec<f32>,
    post_attention_layernorm: Vec<f32>,
    pre_feedforward_layernorm: Vec<f32>,
    post_feedforward_layernorm: Vec<f32>,
    layer_scalar: f32,
    q_proj: Q4Matrix,
    q_norm: Vec<f32>,
    k_proj: Option<Q4Matrix>,
    k_norm: Option<Vec<f32>>,
    v_proj: Option<Q4Matrix>,
    o_proj: Q4Matrix,
    gate_proj: Q4Matrix,
    up_proj: Q4Matrix,
    down_proj: Q4Matrix,
    per_layer_input_gate: Option<Q4Matrix>,
    per_layer_projection: Option<Q4Matrix>,
    post_per_layer_input_norm: Option<Vec<f32>>,
}

struct ModelConfig {
    vocab_size: usize,
    d_model: usize,
    n_layers: usize,
    n_kv_slots: usize,
    ple_dim: usize,
    sliding_window: usize,
    max_seq_hint: usize,
    rms_eps: f32,
    logit_softcap: f32,
    tie_emb: bool,
    has_ple: bool,
    ple_table_offset: u64,
}

struct Model {
    cfg: ModelConfig,
    tok_emb: Q8Table,
    final_norm: Vec<f32>,
    ple_model_proj: Option<Q4Matrix>,
    ple_proj_norm: Option<Vec<f32>>,
    layers: Vec<LayerWeights>,
    ple_file: Option<File>,
    ple_file_size: u64,
    ple_row_buf: Vec<u8>,
}

fn read_header(f: &mut File) -> io::Result<(ModelConfig, Vec<LayerMeta>, u64)> {
    let file_size = f.metadata()?.len();
    let mut magic = [0u8; 8];
    f.read_exact(&mut magic)
        .map_err(|_| invalid_data("Model file is too small (missing 8-byte header)"))?;
    if &magic != MAGIC_MODEL {
        return Err(invalid_data("Invalid model header: expected G4R_Q4_1"));
    }

    let cfg = ModelConfig {
        vocab_size: read_u32(f)? as usize,
        d_model: read_u32(f)? as usize,
        n_layers: read_u32(f)? as usize,
        n_kv_slots: read_u32(f)? as usize,
        ple_dim: read_u32(f)? as usize,
        sliding_window: read_u32(f)? as usize,
        max_seq_hint: read_u32(f)? as usize,
        rms_eps: read_f32(f)?,
        logit_softcap: read_f32(f)?,
        tie_emb: read_u32(f)? != 0,
        has_ple: read_u32(f)? != 0,
        ple_table_offset: read_u64(f)?,
    };

    if cfg.vocab_size == 0 || cfg.d_model == 0 || cfg.n_layers == 0 {
        return Err(invalid_data("Model config has zero vocab_size, d_model, or n_layers"));
    }
    if cfg.n_kv_slots == 0 {
        return Err(invalid_data("Model config has zero n_kv_slots"));
    }
    if cfg.has_ple && cfg.ple_dim == 0 {
        return Err(invalid_data("Model config has has_ple=true with ple_dim=0"));
    }
    if !cfg.rms_eps.is_finite() || cfg.rms_eps <= 0.0 {
        return Err(invalid_data("Model config has invalid rms_eps"));
    }
    if !cfg.logit_softcap.is_finite() || cfg.logit_softcap < 0.0 {
        return Err(invalid_data("Model config has invalid logit_softcap"));
    }

    let mut metas = Vec::with_capacity(cfg.n_layers);
    let mut owned_slots = 0usize;
    for _ in 0..cfg.n_layers {
        let flags = read_u32(f)?;
        let m = LayerMeta {
            is_global: (flags & 1) != 0,
            is_kv_shared: (flags & 2) != 0,
            k_eq_v: (flags & 4) != 0,
            kv_slot: read_u32(f)? as usize,
            n_q_heads: read_u32(f)? as usize,
            n_kv_heads: read_u32(f)? as usize,
            head_dim: read_u32(f)? as usize,
            d_ff: read_u32(f)? as usize,
            rope_theta: read_f32(f)?,
            partial_rotary_factor: read_f32(f)?,
        };
        if m.n_q_heads == 0 || m.n_kv_heads == 0 || m.head_dim == 0 || m.d_ff == 0 {
            return Err(invalid_data("Layer metadata has zero head or FFN dimension"));
        }
        if m.n_q_heads % m.n_kv_heads != 0 {
            return Err(invalid_data("Layer n_q_heads must be divisible by n_kv_heads"));
        }
        if m.kv_slot >= cfg.n_kv_slots {
            return Err(invalid_data("Layer kv_slot exceeds n_kv_slots"));
        }
        if !m.rope_theta.is_finite() || m.rope_theta <= 0.0 {
            return Err(invalid_data("Layer metadata has invalid rope_theta"));
        }
        if !m.partial_rotary_factor.is_finite() || m.partial_rotary_factor < 0.0 {
            return Err(invalid_data("Layer metadata has invalid partial_rotary_factor"));
        }
        if !m.is_kv_shared {
            owned_slots += 1;
        }
        metas.push(m);
    }

    if owned_slots != cfg.n_kv_slots {
        return Err(invalid_data("Non-shared layer count does not match n_kv_slots"));
    }

    let (expected_hot, _, _, _) = compute_sizes_and_params(&cfg, &metas)
        .ok_or_else(|| invalid_data("Model size computation overflow"))?;
    if file_size < expected_hot {
        return Err(invalid_data(&format!(
            "Model file appears truncated: got {} bytes, expected at least {} bytes for dense weights",
            file_size, expected_hot
        )));
    }
    if cfg.has_ple {
        if cfg.ple_table_offset < expected_hot || cfg.ple_table_offset > file_size {
            return Err(invalid_data("Invalid ple_table_offset in model header"));
        }
        let row_bytes = 4u64
            .checked_add((cfg.n_layers as u64).checked_mul(cfg.ple_dim as u64).ok_or_else(|| invalid_data("PLE size overflow"))?)
            .ok_or_else(|| invalid_data("PLE row byte overflow"))?;
        let ple_bytes = (cfg.vocab_size as u64)
            .checked_mul(row_bytes)
            .ok_or_else(|| invalid_data("PLE table byte overflow"))?;
        let end = cfg
            .ple_table_offset
            .checked_add(ple_bytes)
            .ok_or_else(|| invalid_data("PLE table end offset overflow"))?;
        if end > file_size {
            return Err(invalid_data(&format!(
                "Model file truncated in PLE table: need {} bytes, file has {} bytes",
                end, file_size
            )));
        }
    }

    Ok((cfg, metas, file_size))
}

/// Computes (expected_hot_bytes, dense_params, ple_table_params, ple_proj_params).
fn compute_sizes_and_params(
    cfg: &ModelConfig,
    metas: &[LayerMeta],
) -> Option<(u64, u64, u64, u64)> {
    let v = cfg.vocab_size as u64;
    let d = cfg.d_model as u64;
    let l = cfg.n_layers as u64;
    let p = cfg.ple_dim as u64;

    // 8 magic + 11*4 + 8 (ple_table_offset) + n_layers * (8*4)
    let mut bytes = 8u64.checked_add(52)?.checked_add(l.checked_mul(32)?)?;
    bytes = bytes.checked_add(Q8Table::byte_size(cfg.vocab_size, cfg.d_model)?)?;
    bytes = bytes.checked_add(d.checked_mul(4)?)?; // final_norm

    let mut dense_params = v.checked_mul(d)?.checked_add(d)?;
    let mut ple_proj_params = 0u64;
    let ple_table_params = if cfg.has_ple {
        l.checked_mul(v)?.checked_mul(p)?
    } else {
        0u64
    };

    if cfg.has_ple {
        bytes = bytes.checked_add(Q4Matrix::byte_size(cfg.n_layers * cfg.ple_dim, cfg.d_model)?)?;
        bytes = bytes.checked_add(p.checked_mul(4)?)?; // ple_proj_norm
        ple_proj_params = ple_proj_params.checked_add(l.checked_mul(p)?.checked_mul(d)?.checked_add(p)?)?;
    }

    for m in metas {
        let q_dim = m.n_q_heads.checked_mul(m.head_dim)?;
        let kv_dim = m.n_kv_heads.checked_mul(m.head_dim)?;
        let hd = m.head_dim as u64;
        let qd = q_dim as u64;
        let kvd = kv_dim as u64;
        let ff = m.d_ff as u64;

        // 4 layernorms (d each) + layer_scalar (4 bytes)
        bytes = bytes.checked_add(d.checked_mul(16)?)?.checked_add(4)?;
        dense_params = dense_params.checked_add(d.checked_mul(4)?.checked_add(1)?)?;

        bytes = bytes.checked_add(Q4Matrix::byte_size(q_dim, cfg.d_model)?)?; // q_proj
        bytes = bytes.checked_add(hd.checked_mul(4)?)?; // q_norm
        dense_params = dense_params.checked_add(qd.checked_mul(d)?.checked_add(hd)?)?;

        if !m.is_kv_shared {
            bytes = bytes.checked_add(Q4Matrix::byte_size(kv_dim, cfg.d_model)?)?; // k_proj
            bytes = bytes.checked_add(hd.checked_mul(4)?)?; // k_norm
            dense_params = dense_params.checked_add(kvd.checked_mul(d)?.checked_add(hd)?)?;
            if !m.k_eq_v {
                bytes = bytes.checked_add(Q4Matrix::byte_size(kv_dim, cfg.d_model)?)?; // v_proj
                dense_params = dense_params.checked_add(kvd.checked_mul(d)?)?;
            }
        }

        bytes = bytes.checked_add(Q4Matrix::byte_size(cfg.d_model, q_dim)?)?; // o_proj
        bytes = bytes.checked_add(Q4Matrix::byte_size(m.d_ff, cfg.d_model)?)?; // gate_proj
        bytes = bytes.checked_add(Q4Matrix::byte_size(m.d_ff, cfg.d_model)?)?; // up_proj
        bytes = bytes.checked_add(Q4Matrix::byte_size(cfg.d_model, m.d_ff)?)?; // down_proj
        dense_params = dense_params
            .checked_add(d.checked_mul(qd)?)?
            .checked_add(ff.checked_mul(d)?.checked_mul(3)?)?;

        if cfg.has_ple {
            bytes = bytes.checked_add(Q4Matrix::byte_size(cfg.ple_dim, cfg.d_model)?)?; // gate
            bytes = bytes.checked_add(Q4Matrix::byte_size(cfg.d_model, cfg.ple_dim)?)?; // proj
            bytes = bytes.checked_add(d.checked_mul(4)?)?; // post norm
            ple_proj_params = ple_proj_params
                .checked_add(p.checked_mul(d)?.checked_mul(2)?)?
                .checked_add(d)?;
        }
    }

    Some((bytes, dense_params, ple_table_params, ple_proj_params))
}

impl Model {
    fn load(path: &str) -> io::Result<Self> {
        let mut f = File::open(path)?;
        let (cfg, metas, file_size) = read_header(&mut f)?;

        let d = cfg.d_model;
        let tok_emb = Q8Table::read(&mut f, cfg.vocab_size, d)?;
        let final_norm = read_f32_vec(&mut f, d)?;

        let (ple_model_proj, ple_proj_norm) = if cfg.has_ple {
            let mp = Q4Matrix::read(&mut f, cfg.n_layers * cfg.ple_dim, d)?;
            let pn = read_f32_vec(&mut f, cfg.ple_dim)?;
            (Some(mp), Some(pn))
        } else {
            (None, None)
        };

        let mut layers = Vec::with_capacity(cfg.n_layers);
        for m in metas {
            let input_layernorm = read_f32_vec(&mut f, d)?;
            let post_attention_layernorm = read_f32_vec(&mut f, d)?;
            let pre_feedforward_layernorm = read_f32_vec(&mut f, d)?;
            let post_feedforward_layernorm = read_f32_vec(&mut f, d)?;
            let layer_scalar = read_f32(&mut f)?;

            let q_dim = m.n_q_heads * m.head_dim;
            let kv_dim = m.n_kv_heads * m.head_dim;
            let q_proj = Q4Matrix::read(&mut f, q_dim, d)?;
            let q_norm = read_f32_vec(&mut f, m.head_dim)?;

            let (k_proj, k_norm, v_proj) = if !m.is_kv_shared {
                let kp = Q4Matrix::read(&mut f, kv_dim, d)?;
                let kn = read_f32_vec(&mut f, m.head_dim)?;
                let vp = if !m.k_eq_v {
                    Some(Q4Matrix::read(&mut f, kv_dim, d)?)
                } else {
                    None
                };
                (Some(kp), Some(kn), vp)
            } else {
                (None, None, None)
            };

            let o_proj = Q4Matrix::read(&mut f, d, q_dim)?;
            let gate_proj = Q4Matrix::read(&mut f, m.d_ff, d)?;
            let up_proj = Q4Matrix::read(&mut f, m.d_ff, d)?;
            let down_proj = Q4Matrix::read(&mut f, d, m.d_ff)?;

            let (per_layer_input_gate, per_layer_projection, post_per_layer_input_norm) =
                if cfg.has_ple {
                    let g = Q4Matrix::read(&mut f, cfg.ple_dim, d)?;
                    let p = Q4Matrix::read(&mut f, d, cfg.ple_dim)?;
                    let n = read_f32_vec(&mut f, d)?;
                    (Some(g), Some(p), Some(n))
                } else {
                    (None, None, None)
                };

            layers.push(LayerWeights {
                meta: m,
                input_layernorm,
                post_attention_layernorm,
                pre_feedforward_layernorm,
                post_feedforward_layernorm,
                layer_scalar,
                q_proj,
                q_norm,
                k_proj,
                k_norm,
                v_proj,
                o_proj,
                gate_proj,
                up_proj,
                down_proj,
                per_layer_input_gate,
                per_layer_projection,
                post_per_layer_input_norm,
            });
        }

        let ple_row_bytes = 4 + cfg.n_layers * cfg.ple_dim;
        let ple_file = if cfg.has_ple {
            Some(File::open(path)?)
        } else {
            None
        };
        let ple_row_buf = if cfg.has_ple {
            vec![0u8; ple_row_bytes]
        } else {
            Vec::new()
        };

        Ok(Self {
            cfg,
            tok_emb,
            final_norm,
            ple_model_proj,
            ple_proj_norm,
            layers,
            ple_file,
            ple_file_size: file_size,
            ple_row_buf,
        })
    }

    fn read_ple_row(&mut self, token_id: usize, out: &mut [f32]) -> io::Result<()> {
        if token_id >= self.cfg.vocab_size {
            return Err(invalid_data("Token ID out of range for PLE table lookup"));
        }
        let total_ple = self.cfg.n_layers * self.cfg.ple_dim;
        let row_bytes = 4 + total_ple;
        let offset = self
            .cfg
            .ple_table_offset
            .checked_add((token_id as u64) * (row_bytes as u64))
            .ok_or_else(|| invalid_data("PLE seek offset overflow"))?;
        if offset.saturating_add(row_bytes as u64) > self.ple_file_size {
            return Err(invalid_data("PLE seek exceeds model file size"));
        }
        let f = self
            .ple_file
            .as_mut()
            .ok_or_else(|| invalid_data("PLE file handle not open"))?;
        f.seek(SeekFrom::Start(offset))?;
        f.read_exact(&mut self.ple_row_buf)?;
        let scale = f32::from_le_bytes([
            self.ple_row_buf[0],
            self.ple_row_buf[1],
            self.ple_row_buf[2],
            self.ple_row_buf[3],
        ]) * (self.cfg.ple_dim as f32).sqrt();
        for i in 0..total_ple {
            let q = self.ple_row_buf[4 + i] as i8;
            out[i] = (q as f32) * scale;
        }
        Ok(())
    }
}

// ============================================================================
// KV-Cache & Runtime Scratch State
// ============================================================================

struct KvSlotCache {
    is_global: bool,
    max_len: usize,
    k: Vec<f32>,
    v: Vec<f32>,
}

impl KvSlotCache {
    fn new(is_global: bool, n_kv_heads: usize, head_dim: usize, max_len: usize) -> Self {
        let sz = max_len * n_kv_heads * head_dim;
        Self {
            is_global,
            max_len,
            k: vec![0.0; sz],
            v: vec![0.0; sz],
        }
    }
}

struct RuntimeState {
    max_ctx: usize,
    kv: Vec<KvSlotCache>,
    x: Vec<f32>,
    xn: Vec<f32>,
    xb: Vec<f32>,
    ple_inputs: Vec<f32>,
    ple_tok: Vec<f32>,
    ple_gate: Vec<f32>,
    ple_out: Vec<f32>,
    q: Vec<f32>,
    k: Vec<f32>,
    v: Vec<f32>,
    att_out: Vec<f32>,
    scores: Vec<f32>,
    ff_gate: Vec<f32>,
    ff_up: Vec<f32>,
    logits: Vec<f32>,
}

impl RuntimeState {
    fn new(m: &Model, max_ctx: usize) -> Self {
        let mut kv = Vec::with_capacity(m.cfg.n_kv_slots);
        let mut max_q = 0usize;
        let mut max_kv = 0usize;
        let mut max_ff = 0usize;
        for lyr in &m.layers {
            let lm = &lyr.meta;
            max_q = max_q.max(lm.n_q_heads * lm.head_dim);
            max_kv = max_kv.max(lm.n_kv_heads * lm.head_dim);
            max_ff = max_ff.max(lm.d_ff);
            if !lm.is_kv_shared {
                // Local layers only ever need sliding_window tokens; global layers capped at max_ctx
                let cap = if lm.is_global {
                    max_ctx
                } else {
                    max_ctx.min(m.cfg.sliding_window.max(1))
                };
                kv.push(KvSlotCache::new(lm.is_global, lm.n_kv_heads, lm.head_dim, cap));
            }
        }
        let d = m.cfg.d_model;
        let ple_total = m.cfg.n_layers * m.cfg.ple_dim;
        Self {
            max_ctx,
            kv,
            x: vec![0.0; d],
            xn: vec![0.0; d],
            xb: vec![0.0; d],
            ple_inputs: vec![0.0; ple_total],
            ple_tok: vec![0.0; ple_total],
            ple_gate: vec![0.0; m.cfg.ple_dim],
            ple_out: vec![0.0; d],
            q: vec![0.0; max_q],
            k: vec![0.0; max_kv],
            v: vec![0.0; max_kv],
            att_out: vec![0.0; max_q],
            scores: vec![0.0; max_ctx],
            ff_gate: vec![0.0; max_ff],
            ff_up: vec![0.0; max_ff],
            logits: vec![0.0; m.cfg.vocab_size],
        }
    }
}

fn forward_token(
    model: &mut Model,
    st: &mut RuntimeState,
    token_id: usize,
    pos: usize,
    threads: usize,
) -> io::Result<()> {
    let d = model.cfg.d_model;
    let eps = model.cfg.rms_eps;
    let embed_scale = (d as f32).sqrt();

    // 1. Main token embedding (scaled by sqrt(d_model))
    model.tok_emb.embed_into(&mut st.x, token_id, embed_scale);

    // 2. Build Per-Layer Embedding input tensor (streamed 1 row from disk)
    if model.cfg.has_ple {
        let pd = model.cfg.ple_dim;
        let inv_sqrt_d = 1.0 / (d as f32).sqrt();
        let inv_sqrt_2 = std::f32::consts::FRAC_1_SQRT_2;
        model.read_ple_row(token_id, &mut st.ple_tok)?;
        let mp = model.ple_model_proj.as_ref().unwrap();
        let pn = model.ple_proj_norm.as_ref().unwrap();
        mp.matvec(&mut st.ple_inputs, &st.x, threads);
        for l in 0..model.cfg.n_layers {
            let slice = &mut st.ple_inputs[l * pd..(l + 1) * pd];
            for v in slice.iter_mut() {
                *v *= inv_sqrt_d;
            }
            rms_norm_scale_inplace(slice, pn, eps);
            let tok_slice = &st.ple_tok[l * pd..(l + 1) * pd];
            for j in 0..pd {
                slice[j] = (slice[j] + tok_slice[j]) * inv_sqrt_2;
            }
        }
    }

    // 3. Transformer decoder layers
    for (li, lyr) in model.layers.iter().enumerate() {
        let lm = &lyr.meta;
        let q_dim = lm.n_q_heads * lm.head_dim;
        let kv_dim = lm.n_kv_heads * lm.head_dim;
        let hd = lm.head_dim;
        let group = lm.n_q_heads / lm.n_kv_heads;

        // Pre-attention RMSNorm
        rms_norm_scale(&mut st.xn, &st.x, &lyr.input_layernorm, eps);

        // Q projection + Q norm + RoPE / p-RoPE
        lyr.q_proj.matvec(&mut st.q[..q_dim], &st.xn, threads);
        for h in 0..lm.n_q_heads {
            let qh = &mut st.q[h * hd..(h + 1) * hd];
            rms_norm_scale_inplace(qh, &lyr.q_norm, eps);
            apply_rope(qh, pos, hd, lm.rope_theta, lm.partial_rotary_factor);
        }

        // K/V update if this layer owns a KV cache slot
        let slot = &mut st.kv[lm.kv_slot];
        let cache_pos = if slot.is_global { pos } else { pos % slot.max_len };
        if !lm.is_kv_shared {
            let kp = lyr.k_proj.as_ref().unwrap();
            let kn = lyr.k_norm.as_ref().unwrap();
            kp.matvec(&mut st.k[..kv_dim], &st.xn, threads);
            if lm.k_eq_v {
                st.v[..kv_dim].copy_from_slice(&st.k[..kv_dim]);
            } else {
                lyr.v_proj
                    .as_ref()
                    .unwrap()
                    .matvec(&mut st.v[..kv_dim], &st.xn, threads);
            }
            for h in 0..lm.n_kv_heads {
                let kh = &mut st.k[h * hd..(h + 1) * hd];
                rms_norm_scale_inplace(kh, kn, eps);
                apply_rope(kh, pos, hd, lm.rope_theta, lm.partial_rotary_factor);
                // Gemma 4 uses scale-free RMSNorm on V
                let vh = &mut st.v[h * hd..(h + 1) * hd];
                rms_norm_no_scale_inplace(vh, eps);
            }
            let base = cache_pos * kv_dim;
            slot.k[base..base + kv_dim].copy_from_slice(&st.k[..kv_dim]);
            slot.v[base..base + kv_dim].copy_from_slice(&st.v[..kv_dim]);
        }

        // Sliding-window vs global causal attention
        let valid_len = (pos + 1).min(slot.max_len);
        let t_start = if slot.is_global {
            0
        } else {
            (pos + 1).saturating_sub(slot.max_len)
        };
        // Gemma 4 uses scaling=1.0 (QK RMSNorm already controls magnitude).
        let attn_scale = 1.0f32;

        for h in 0..lm.n_q_heads {
            let kvh = h / group;
            let qh = &st.q[h * hd..(h + 1) * hd];
            let mut max_s = f32::NEG_INFINITY;
            for (si, t) in (t_start..=pos).enumerate() {
                let ct = if slot.is_global { t } else { t % slot.max_len };
                let kh = &slot.k[(ct * kv_dim + kvh * hd)..(ct * kv_dim + (kvh + 1) * hd)];
                let mut dot = 0.0f32;
                for j in 0..hd {
                    dot += qh[j] * kh[j];
                }
                let s = dot * attn_scale;
                st.scores[si] = s;
                if s > max_s {
                    max_s = s;
                }
            }
            let mut sum_e = 0.0f32;
            for si in 0..valid_len {
                let e = (st.scores[si] - max_s).exp();
                st.scores[si] = e;
                sum_e += e;
            }
            let inv_sum = 1.0 / sum_e.max(1e-12);
            let oh = &mut st.att_out[h * hd..(h + 1) * hd];
            oh.fill(0.0);
            for (si, t) in (t_start..=pos).enumerate() {
                let ct = if slot.is_global { t } else { t % slot.max_len };
                let w = st.scores[si] * inv_sum;
                let vh = &slot.v[(ct * kv_dim + kvh * hd)..(ct * kv_dim + (kvh + 1) * hd)];
                for j in 0..hd {
                    oh[j] += w * vh[j];
                }
            }
        }

        // Output projection + post-attention norm + residual
        lyr.o_proj.matvec(&mut st.xb, &st.att_out[..q_dim], threads);
        rms_norm_scale_inplace(&mut st.xb, &lyr.post_attention_layernorm, eps);
        for i in 0..d {
            st.x[i] += st.xb[i];
        }

        // GeGLU MLP
        rms_norm_scale(&mut st.xn, &st.x, &lyr.pre_feedforward_layernorm, eps);
        let d_ff = lm.d_ff;
        lyr.gate_proj
            .matvec(&mut st.ff_gate[..d_ff], &st.xn, threads);
        lyr.up_proj.matvec(&mut st.ff_up[..d_ff], &st.xn, threads);
        for i in 0..d_ff {
            st.ff_gate[i] = gelu_tanh(st.ff_gate[i]) * st.ff_up[i];
        }
        lyr.down_proj
            .matvec(&mut st.xb, &st.ff_gate[..d_ff], threads);
        rms_norm_scale_inplace(&mut st.xb, &lyr.post_feedforward_layernorm, eps);
        for i in 0..d {
            st.x[i] += st.xb[i];
        }

        // Per-Layer Embedding gate + projection residual
        if model.cfg.has_ple {
            let pd = model.cfg.ple_dim;
            let ple_slice = &st.ple_inputs[li * pd..(li + 1) * pd];
            let g = lyr.per_layer_input_gate.as_ref().unwrap();
            let p = lyr.per_layer_projection.as_ref().unwrap();
            let n = lyr.post_per_layer_input_norm.as_ref().unwrap();
            g.matvec(&mut st.ple_gate, &st.x, threads);
            for j in 0..pd {
                st.ple_gate[j] = gelu_tanh(st.ple_gate[j]) * ple_slice[j];
            }
            p.matvec(&mut st.ple_out, &st.ple_gate, threads);
            rms_norm_scale_inplace(&mut st.ple_out, n, eps);
            for i in 0..d {
                st.x[i] += st.ple_out[i];
            }
        }

        // Layer scalar
        if (lyr.layer_scalar - 1.0).abs() > 1e-7 {
            let ls = lyr.layer_scalar;
            for i in 0..d {
                st.x[i] *= ls;
            }
        }
    }

    // 4. Final norm + tied INT8 LM head + logit softcapping
    rms_norm_scale(&mut st.xn, &st.x, &model.final_norm, eps);
    model.tok_emb.matvec(&mut st.logits, &st.xn, threads);
    if model.cfg.logit_softcap > 0.0 {
        let cap = model.cfg.logit_softcap;
        let inv_cap = 1.0 / cap;
        for v in st.logits.iter_mut() {
            *v = (*v * inv_cap).tanh() * cap;
        }
    }
    Ok(())
}

// ============================================================================
// SentencePiece Tokenizer (`G4T_SP01`)
// ============================================================================

struct Tokenizer {
    bos_id: usize,
    eos_id: usize,
    eot_id: usize,
    pieces: Vec<Vec<u8>>,
    piece_to_id: HashMap<Vec<u8>, usize>,
    max_piece_len: usize,
    scores: Vec<f32>,
}

impl Tokenizer {
    fn inspect(path: &str) -> io::Result<(usize, u64)> {
        let mut f = File::open(path)?;
        let file_size = f.metadata()?.len();
        let mut magic = [0u8; 8];
        f.read_exact(&mut magic)
            .map_err(|_| invalid_data("Tokenizer file is too small (missing 8-byte header)"))?;
        if &magic != MAGIC_TOK {
            return Err(invalid_data("Invalid tokenizer header: expected G4T_SP01"));
        }
        let vocab_size = read_u32(&mut f)? as usize;
        if vocab_size == 0 || vocab_size > 2_000_000 {
            return Err(invalid_data("Invalid tokenizer vocab_size"));
        }
        let bos_id = read_u32(&mut f)? as usize;
        let eos_id = read_u32(&mut f)? as usize;
        let eot_id = read_u32(&mut f)? as usize;
        if bos_id >= vocab_size || eos_id >= vocab_size || eot_id >= vocab_size {
            return Err(invalid_data("Tokenizer special token ID out of range"));
        }
        let mut offset: u64 = 24;
        let mut scratch = Vec::new();
        for _ in 0..vocab_size {
            let len = read_u16(&mut f)? as usize;
            let _score = read_f32(&mut f)?;
            offset = offset
                .checked_add(6 + len as u64)
                .ok_or_else(|| invalid_data("Tokenizer offset overflow"))?;
            if offset > file_size {
                return Err(invalid_data("Tokenizer file is truncated inside piece table"));
            }
            scratch.resize(len, 0u8);
            f.read_exact(&mut scratch)?;
        }
        Ok((vocab_size, file_size))
    }

    fn load(path: &str) -> io::Result<Self> {
        let mut f = File::open(path)?;
        let mut magic = [0u8; 8];
        f.read_exact(&mut magic)?;
        if &magic != MAGIC_TOK {
            return Err(invalid_data("Invalid tokenizer magic (expected G4T_SP01)"));
        }
        let vocab_size = read_u32(&mut f)? as usize;
        if vocab_size == 0 || vocab_size > 2_000_000 {
            return Err(invalid_data("Invalid tokenizer vocab_size"));
        }
        let bos_id = read_u32(&mut f)? as usize;
        let eos_id = read_u32(&mut f)? as usize;
        let eot_id = read_u32(&mut f)? as usize;

        let mut pieces = Vec::with_capacity(vocab_size);
        let mut scores = Vec::with_capacity(vocab_size);
        let mut piece_to_id = HashMap::with_capacity(vocab_size);
        let mut max_piece_len = 1usize;

        for id in 0..vocab_size {
            let len = read_u16(&mut f)? as usize;
            let score = read_f32(&mut f)?;
            let mut raw = vec![0u8; len];
            f.read_exact(&mut raw)?;
            if len > max_piece_len {
                max_piece_len = len;
            }
            piece_to_id.entry(raw.clone()).or_insert(id);
            pieces.push(raw);
            scores.push(score);
        }

        Ok(Self {
            bos_id: bos_id.min(vocab_size - 1),
            eos_id,
            eot_id,
            pieces,
            piece_to_id,
            max_piece_len,
            scores,
        })
    }

    fn encode(&self, text: &str, add_bos: bool) -> Vec<usize> {
        // SentencePiece whitespace marker U+2581
        let sp = text.replace(' ', "\u{2581}");
        let bytes = sp.as_bytes();
        let n = bytes.len();

        let mut dp_score = vec![f32::NEG_INFINITY; n + 1];
        let mut dp_prev = vec![0usize; n + 1];
        let mut dp_tok = vec![0usize; n + 1];
        dp_score[0] = 0.0;

        for i in 0..n {
            if !dp_score[i].is_finite() {
                continue;
            }
            let max_end = (i + self.max_piece_len).min(n);
            let mut matched = false;
            for j in (i + 1)..=max_end {
                if let Some(&tid) = self.piece_to_id.get(&bytes[i..j]) {
                    let cand = dp_score[i] + self.scores[tid];
                    if cand > dp_score[j] {
                        dp_score[j] = cand;
                        dp_prev[j] = i;
                        dp_tok[j] = tid;
                    }
                    matched = true;
                }
            }
            if !matched {
                // Byte fallback <0xXX>
                let key = format!("<0x{:02X}>", bytes[i]);
                let tid = self.piece_to_id.get(key.as_bytes()).copied().unwrap_or(0);
                let cand = dp_score[i] - 100.0;
                if cand > dp_score[i + 1] {
                    dp_score[i + 1] = cand;
                    dp_prev[i + 1] = i;
                    dp_tok[i + 1] = tid;
                }
            }
        }

        let mut rev = Vec::new();
        let mut cur = n;
        while cur > 0 {
            rev.push(dp_tok[cur]);
            cur = dp_prev[cur];
        }
        rev.reverse();

        let mut out = Vec::with_capacity(rev.len() + 1);
        if add_bos {
            out.push(self.bos_id);
        }
        out.extend(rev);
        out
    }

    fn decode_token(&self, tid: usize) -> Vec<u8> {
        if tid >= self.pieces.len() {
            return Vec::new();
        }
        let raw = &self.pieces[tid];
        if raw.len() == 6 && raw.starts_with(b"<0x") && raw.ends_with(b">") {
            if let Ok(s) = std::str::from_utf8(&raw[3..5]) {
                if let Ok(b) = u8::from_str_radix(s, 16) {
                    return vec![b];
                }
            }
        }
        let s = String::from_utf8_lossy(raw);
        s.replace('\u{2581}', " ").into_bytes()
    }
}

// ============================================================================
// Sampling (Xorshift64* + O(V) select_nth_unstable Top-K/Top-P)
// ============================================================================

struct Rng(u64);
impl Rng {
    fn new(seed: u64) -> Self {
        let s = seed.wrapping_add(0x9E37_79B9_7F4A_7C15);
        Self(if s == 0 { 0x9E37_79B9_7F4A_7C15 } else { s })
    }

    #[inline]
    fn next_f32(&mut self) -> f32 {
        let mut x = self.0;
        x ^= x >> 12;
        x ^= x << 25;
        x ^= x >> 27;
        self.0 = x;
        ((x.wrapping_mul(0x2545_F491_4F6C_DD1D) >> 40) as f32) / ((1u32 << 24) as f32)
    }
}

fn sample_token(
    logits: &mut [f32],
    history: &[usize],
    temp: f32,
    top_k: usize,
    top_p: f32,
    rep_pen: f32,
    rng: &mut Rng,
) -> usize {
    if (rep_pen - 1.0).abs() > 1e-4 {
        let start = history.len().saturating_sub(128);
        for &tid in &history[start..] {
            if tid < logits.len() {
                if logits[tid] > 0.0 {
                    logits[tid] /= rep_pen;
                } else {
                    logits[tid] *= rep_pen;
                }
            }
        }
    }
    if temp <= 1e-5 {
        let mut best_i = 0usize;
        let mut best_v = f32::NEG_INFINITY;
        for (i, &v) in logits.iter().enumerate() {
            if v > best_v {
                best_v = v;
                best_i = i;
            }
        }
        return best_i;
    }

    let k = top_k.max(1).min(logits.len());
    let inv_temp = 1.0 / temp;
    let mut top: Vec<(usize, f32)> = logits
        .iter()
        .enumerate()
        .map(|(i, &v)| (i, v * inv_temp))
        .collect();
    top.select_nth_unstable_by(k - 1, |a, b| {
        b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal)
    });
    top.truncate(k);
    top.sort_by(|a, b| b.1.partial_cmp(&a.1).unwrap_or(std::cmp::Ordering::Equal));

    let max_l = top[0].1;
    let mut probs: Vec<(usize, f32)> = top
        .into_iter()
        .map(|(i, v)| (i, (v - max_l).exp()))
        .collect();
    let sum: f32 = probs.iter().map(|p| p.1).sum::<f32>().max(1e-12);
    for p in &mut probs {
        p.1 /= sum;
    }
    let mut cum = 0.0f32;
    let mut cutoff = probs.len();
    for (idx, p) in probs.iter().enumerate() {
        cum += p.1;
        if cum >= top_p {
            cutoff = idx + 1;
            break;
        }
    }
    probs.truncate(cutoff.max(1));
    let renorm: f32 = probs.iter().map(|p| p.1).sum();
    let r = rng.next_f32() * renorm;
    let mut acc = 0.0f32;
    for &(tid, p) in &probs {
        acc += p;
        if acc >= r {
            return tid;
        }
    }
    probs.last().map(|&(tid, _)| tid).unwrap_or(0)
}

// ============================================================================
// Stop-Tag Stripping & Raw-Byte UTF-8 Streaming Decoder
// ============================================================================

#[inline]
fn find_first_stop_tag(haystack: &[u8]) -> Option<usize> {
    let mut earliest: Option<usize> = None;
    for &tag in STOP_TAGS {
        if haystack.len() >= tag.len() {
            if let Some(pos) = haystack.windows(tag.len()).position(|w| w == tag) {
                earliest = Some(match earliest {
                    Some(prev) => prev.min(pos),
                    None => pos,
                });
            }
        }
    }
    earliest
}

#[inline]
fn max_trailing_stop_prefix_len(buf: &[u8]) -> usize {
    let mut best = 0usize;
    for &tag in STOP_TAGS {
        let max_k = buf.len().min(tag.len().saturating_sub(1));
        for k in (1..=max_k).rev() {
            if buf[buf.len() - k..] == tag[..k] {
                if k > best {
                    best = k;
                }
                break;
            }
        }
    }
    best
}

fn drain_stream_chunk(pending: &mut Vec<u8>) -> Option<(String, usize)> {
    let hold_for_tag = max_trailing_stop_prefix_len(pending);
    let safe_limit = pending.len().saturating_sub(hold_for_tag);
    if safe_limit == 0 {
        return None;
    }
    match std::str::from_utf8(&pending[..safe_limit]) {
        Ok(s) => {
            let owned = s.to_string();
            pending.drain(..safe_limit);
            Some((owned, safe_limit))
        }
        Err(e) => {
            let valid_up_to = e.valid_up_to();
            if valid_up_to > 0 {
                let owned = String::from_utf8(pending[..valid_up_to].to_vec()).ok()?;
                pending.drain(..valid_up_to);
                Some((owned, valid_up_to))
            } else if let Some(bad_len) = e.error_len() {
                let consumed = bad_len.min(safe_limit);
                pending.drain(..consumed);
                Some(("\u{FFFD}".to_string(), consumed))
            } else if hold_for_tag > 0 {
                let replaced = String::from_utf8_lossy(&pending[..safe_limit]).into_owned();
                pending.drain(..safe_limit);
                Some((replaced, safe_limit))
            } else {
                None
            }
        }
    }
}

// ============================================================================
// Loaded Engine Container & C ABI Helpers
// ============================================================================

pub struct EngineState {
    model: Model,
    tokenizer: Tokenizer,
    runtime: RuntimeState,
    threads: usize,
}

type TokenCallback = extern "C" fn(
    user_ctx: *mut c_void,
    utf8_ptr: *const u8,
    utf8_len: usize,
    generated_tokens: i32,
    total_bytes: i32,
    elapsed_ms: i64,
);

unsafe fn c_str_to_string(ptr: *const c_char) -> Result<String, String> {
    if ptr.is_null() {
        return Err("Null string pointer".to_string());
    }
    CStr::from_ptr(ptr)
        .to_str()
        .map(|s| s.to_string())
        .map_err(|_| "Invalid UTF-8 path or prompt".to_string())
}

unsafe fn write_c_buf(buf: *mut c_char, cap: usize, text: &str) {
    if buf.is_null() || cap == 0 {
        return;
    }
    let bytes = text.as_bytes();
    let n = bytes.len().min(cap - 1);
    std::ptr::copy_nonoverlapping(bytes.as_ptr(), buf as *mut u8, n);
    *buf.add(n) = 0;
}

fn inspect_model_impl(path: &str) -> Result<String, String> {
    let mut f = File::open(path).map_err(|e| format!("Failed to open model: {}", e))?;
    let (cfg, metas, file_size) =
        read_header(&mut f).map_err(|e| format!("Invalid G4R_Q4_1 model: {}", e))?;
    let (_, dense, ple_tables, ple_proj) =
        compute_sizes_and_params(&cfg, &metas).ok_or_else(|| "Param count overflow".to_string())?;
    let total = dense.saturating_add(ple_tables).saturating_add(ple_proj);
    let first = &metas[0];
    let max_ctx = cfg.max_seq_hint.clamp(128, MAX_MOBILE_CTX);

    Ok(format!(
        "{{\"format\":\"G4R_Q4_1\",\"vocabSize\":{},\"dModel\":{},\"nLayers\":{},\"nQHeads\":{},\"nKvHeads\":{},\"headDim\":{},\"dFf\":{},\"dPle\":{},\"maxSeqLen\":{},\"tieEmbeddings\":{},\"totalParams\":{},\"denseParams\":{},\"pleTableParams\":{},\"pleProjParams\":{},\"fileSizeBytes\":{}}}",
        cfg.vocab_size,
        cfg.d_model,
        cfg.n_layers,
        first.n_q_heads,
        first.n_kv_heads,
        first.head_dim,
        first.d_ff,
        cfg.ple_dim,
        max_ctx,
        if cfg.tie_emb { "true" } else { "false" },
        total,
        dense,
        ple_tables,
        ple_proj,
        file_size
    ))
}

fn inspect_tokenizer_impl(path: &str) -> Result<String, String> {
    let (vocab_size, file_size) =
        Tokenizer::inspect(path).map_err(|e| format!("Invalid G4T_SP01 tokenizer: {}", e))?;
    Ok(format!(
        "{{\"format\":\"G4T_SP01\",\"vocabSize\":{},\"mergesCount\":0,\"fileSizeBytes\":{}}}",
        vocab_size, file_size
    ))
}

fn load_engine_impl(model_path: &str, tok_path: &str) -> Result<EngineState, String> {
    let tokenizer =
        Tokenizer::load(tok_path).map_err(|e| format!("Failed to load G4T_SP01 tokenizer: {}", e))?;
    let model = Model::load(model_path).map_err(|e| format!("Failed to load G4R_Q4_1 model: {}", e))?;
    if tokenizer.pieces.len() != model.cfg.vocab_size {
        return Err(format!(
            "Vocab size mismatch: model expects {}, tokenizer has {}",
            model.cfg.vocab_size,
            tokenizer.pieces.len()
        ));
    }
    let max_ctx = model.cfg.max_seq_hint.clamp(128, MAX_MOBILE_CTX);
    let runtime = RuntimeState::new(&model, max_ctx);
    let threads = std::thread::available_parallelism()
        .map(|n| n.get())
        .unwrap_or(4)
        .clamp(1, 4);
    Ok(EngineState {
        model,
        tokenizer,
        runtime,
        threads,
    })
}

// ============================================================================
// Exported C ABI Functions
// ============================================================================

#[no_mangle]
pub unsafe extern "C" fn story_inspect_model(
    path: *const c_char,
    out_json: *mut c_char,
    out_cap: usize,
    err_buf: *mut c_char,
    err_cap: usize,
) -> i32 {
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<String, String> {
        let p = c_str_to_string(path)?;
        inspect_model_impl(&p)
    }));
    match res {
        Ok(Ok(json)) => {
            write_c_buf(out_json, out_cap, &json);
            0
        }
        Ok(Err(e)) => {
            write_c_buf(err_buf, err_cap, &e);
            -1
        }
        Err(_) => {
            write_c_buf(err_buf, err_cap, "Unexpected Rust panic inspecting model");
            -2
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn story_inspect_tokenizer(
    path: *const c_char,
    out_json: *mut c_char,
    out_cap: usize,
    err_buf: *mut c_char,
    err_cap: usize,
) -> i32 {
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<String, String> {
        let p = c_str_to_string(path)?;
        inspect_tokenizer_impl(&p)
    }));
    match res {
        Ok(Ok(json)) => {
            write_c_buf(out_json, out_cap, &json);
            0
        }
        Ok(Err(e)) => {
            write_c_buf(err_buf, err_cap, &e);
            -1
        }
        Err(_) => {
            write_c_buf(err_buf, err_cap, "Unexpected Rust panic inspecting tokenizer");
            -2
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn story_quantize_file(
    _in_path: *const c_char,
    _out_path: *const c_char,
    err_buf: *mut c_char,
    err_cap: usize,
) -> i32 {
    write_c_buf(
        err_buf,
        err_cap,
        "G4R_Q4_1 checkpoints are already pre-quantized (INT4 dense + INT8 PLE/embeddings)",
    );
    -1
}

#[no_mangle]
pub unsafe extern "C" fn story_load_engine(
    model_path: *const c_char,
    tok_path: *const c_char,
    err_buf: *mut c_char,
    err_cap: usize,
) -> *mut EngineState {
    let res = catch_unwind(AssertUnwindSafe(|| -> Result<EngineState, String> {
        let mp = c_str_to_string(model_path)?;
        let tp = c_str_to_string(tok_path)?;
        load_engine_impl(&mp, &tp)
    }));
    match res {
        Ok(Ok(engine)) => Box::into_raw(Box::new(engine)),
        Ok(Err(e)) => {
            write_c_buf(err_buf, err_cap, &e);
            std::ptr::null_mut()
        }
        Err(_) => {
            write_c_buf(err_buf, err_cap, "Unexpected Rust panic loading engine");
            std::ptr::null_mut()
        }
    }
}

#[no_mangle]
pub unsafe extern "C" fn story_free_engine(handle: *mut EngineState) {
    if !handle.is_null() {
        let _ = catch_unwind(AssertUnwindSafe(|| {
            drop(Box::from_raw(handle));
        }));
    }
}

#[no_mangle]
pub extern "C" fn story_create_stop_flag() -> *mut AtomicBool {
    Box::into_raw(Box::new(AtomicBool::new(false)))
}

#[no_mangle]
pub unsafe extern "C" fn story_trigger_stop(flag: *mut AtomicBool) {
    if !flag.is_null() {
        (*flag).store(true, Ordering::Relaxed);
    }
}

#[no_mangle]
pub unsafe extern "C" fn story_reset_stop(flag: *mut AtomicBool) {
    if !flag.is_null() {
        (*flag).store(false, Ordering::Relaxed);
    }
}

#[no_mangle]
pub unsafe extern "C" fn story_free_stop_flag(flag: *mut AtomicBool) {
    if !flag.is_null() {
        drop(Box::from_raw(flag));
    }
}

#[no_mangle]
pub unsafe extern "C" fn story_generate(
    handle: *mut EngineState,
    stop_flag: *mut AtomicBool,
    prompt_ptr: *const c_char,
    max_tokens: i32,
    temp: f32,
    top_k: i32,
    top_p: f32,
    rep_pen: f32,
    seed: u64,
    callback: Option<TokenCallback>,
    user_ctx: *mut c_void,
    err_buf: *mut c_char,
    err_cap: usize,
) -> i32 {
    if handle.is_null() {
        write_c_buf(err_buf, err_cap, "Engine handle is null");
        return -1;
    }

    let res = catch_unwind(AssertUnwindSafe(|| -> Result<i32, String> {
        let engine = &mut *handle;
        let prompt = c_str_to_string(prompt_ptr)?;
        let formatted = format!("<|turn>user\n{}<turn|>\n<|turn>model\n", prompt);
        let prompt_ids = engine.tokenizer.encode(&formatted, true);
        let max_ctx = engine.runtime.max_ctx;
        if prompt_ids.is_empty() || prompt_ids.len() >= max_ctx {
            return Err(format!(
                "Prompt length ({} tokens) out of bounds for max_ctx={}",
                prompt_ids.len(),
                max_ctx
            ));
        }

        let target_tokens = max_tokens.max(1) as usize;
        let temp_safe = temp.max(0.0);
        let top_k_safe = top_k.max(1) as usize;
        let top_p_safe = top_p.clamp(0.01, 1.0);
        let rep_pen_safe = rep_pen.max(1.0);
        let mut rng = Rng::new(seed);
        let threads = engine.threads;

        let t0 = Instant::now();
        for (pos, &tid) in prompt_ids.iter().enumerate() {
            if !stop_flag.is_null() && (*stop_flag).load(Ordering::Relaxed) {
                return Ok(0);
            }
            forward_token(&mut engine.model, &mut engine.runtime, tid, pos, threads)
                .map_err(|e| format!("Prefill failed: {}", e))?;
        }

        let mut history = prompt_ids;
        let mut pos = history.len();
        let mut generated = 0usize;
        let mut emitted_bytes = 0usize;
        let mut pending_raw: Vec<u8> = Vec::with_capacity(64);
        let mut hit_stop = false;

        for _ in 0..target_tokens {
            if !stop_flag.is_null() && (*stop_flag).load(Ordering::Relaxed) {
                break;
            }
            if pos >= max_ctx {
                break;
            }
            let next_id = sample_token(
                &mut engine.runtime.logits,
                &history,
                temp_safe,
                top_k_safe,
                top_p_safe,
                rep_pen_safe,
                &mut rng,
            );
            if next_id == engine.tokenizer.eos_id || next_id == engine.tokenizer.eot_id {
                break;
            }
            history.push(next_id);
            let piece = engine.tokenizer.decode_token(next_id);
            pending_raw.extend_from_slice(&piece);
            generated += 1;

            if let Some(stop_idx) = find_first_stop_tag(&pending_raw) {
                hit_stop = true;
                if stop_idx > 0 {
                    let prefix = String::from_utf8_lossy(&pending_raw[..stop_idx]);
                    emitted_bytes += stop_idx;
                    if let Some(cb) = callback {
                        let ms = t0.elapsed().as_millis() as i64;
                        cb(
                            user_ctx,
                            prefix.as_ptr(),
                            prefix.len(),
                            generated as i32,
                            emitted_bytes as i32,
                            ms,
                        );
                    }
                }
                pending_raw.clear();
                break;
            }

            if let Some(cb) = callback {
                while let Some((chunk, raw_consumed)) = drain_stream_chunk(&mut pending_raw) {
                    emitted_bytes += raw_consumed;
                    let ms = t0.elapsed().as_millis() as i64;
                    cb(
                        user_ctx,
                        chunk.as_ptr(),
                        chunk.len(),
                        generated as i32,
                        emitted_bytes as i32,
                        ms,
                    );
                }
            }

            if pos + 1 < max_ctx && generated < target_tokens {
                forward_token(&mut engine.model, &mut engine.runtime, next_id, pos, threads)
                    .map_err(|e| format!("Decode failed: {}", e))?;
                pos += 1;
            } else {
                break;
            }
        }

        if !hit_stop && !pending_raw.is_empty() {
            let tail = String::from_utf8_lossy(&pending_raw);
            emitted_bytes += pending_raw.len();
            if let Some(cb) = callback {
                let ms = t0.elapsed().as_millis() as i64;
                cb(
                    user_ctx,
                    tail.as_ptr(),
                    tail.len(),
                    generated as i32,
                    emitted_bytes as i32,
                    ms,
                );
            }
        }

        Ok(generated as i32)
    }));

    match res {
        Ok(Ok(count)) => count,
        Ok(Err(e)) => {
            write_c_buf(err_buf, err_cap, &e);
            -1
        }
        Err(_) => {
            write_c_buf(err_buf, err_cap, "Unexpected Rust panic during generation");
            -2
        }
    }
}
