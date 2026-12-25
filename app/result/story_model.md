# StoryPLE — Offline Multilingual Story App (`arm64-v8a`)

## Output Artifacts
- **APK:** `app/result/story_model.apk` (`42.36 MB`, release-signed V2+V3, 16 KB page-aligned, `arm64-v8a` only, Android 7.0+ / API 24–37)
  - Budget: **300.00 MB** max (**257.64 MB** under budget; zero model weights bundled in APK).
- **Signing Keystore:** `app/result/storyple_temp.jks` (gitignored; alias `storyple_temp`, `CN=StoryPLE Dev, O=StoryPLE, L=Siliguri, ST=WB, C=IN`, 25-year validity)
  - Certificate SHA-256: `126b035cd3c51622cc7f86817f26947d3134956c41b92ba441853669009ae070`
  - Note: uninstall any older build signed with a different key once before installing this APK.
- **Native Libraries (uncompressed, 16 KB aligned):**
  - `lib/arm64-v8a/libtranslate_jni.so` (`15.60 MB` — Google ML Kit on-device translation engine; packs downloaded on demand)
  - `lib/arm64-v8a/liblfm2_jni.so` (`5.11 MB` — `llama.cpp` LFM2 inference engine with `DRY` + 256-token repeat/freq/presence anti-loop samplers)
  - `lib/arm64-v8a/libbitnet_jni.so` (`3.57 MB` — `microsoft/BitNet` `bitnet.cpp` inference engine for 1.58-bit `I2_S` GGUF models, isolated JNI symbols via `-Wl,--exclude-libs,ALL`, zero `libc++_shared.so`)
  - `lib/arm64-v8a/libstory_jni.so` (`0.43 MB` — legacy pure-Rust Gemma 4 E2B engine preserved)
- **Package ID:** `com.aistudio.storyple.krvxqm`

## Supported External Offline Models (Excluded from APK)
1. **LFM2-1.2B (`llama.cpp`)** — `LFM2-1.2B-Q4_K_M.gguf` (`731 MB`)
   - Stored in `context.filesDir/models/`
   - One-time download from HuggingFace or import local `.gguf` via SAF (`ACTION_OPEN_DOCUMENT`)
2. **BitNet b1.58-2B-4T (`bitnet.cpp`, `I2_S`)** — `ggml-model-i2_s.gguf` (`1.19 GB` / `1,187,801,280` bytes)
   - Stored in `context.filesDir/models/bitnet/`
   - URL: `https://huggingface.co/microsoft/bitnet-b1.58-2B-4T-gguf/resolve/main/ggml-model-i2_s.gguf`
   - One-time download (with progress bar, MB/total, cancel, resume/retry) or import local `.gguf` via SAF (`ACTION_OPEN_DOCUMENT`)
- **Engine switching:** Select **LFM2** or **BitNet** in **Models** or via the compact chip toggle on **Studio** when both are ready. Both engines share the ML Kit pivot translation pipeline, Story Bible, `Next Beat` continuation, `StoryCoherenceGuard`, and anti-loop samplers (`DRY` + 256-token penalties). Only one native GGUF model stays loaded in RAM at a time.

## Coherence & Anti-Loop Upgrades (Zero Weight Increase)
- **Native anti-loop stack (`llama.cpp` & `bitnet.cpp`):** 256-token penalty window, `frequency_penalty = 0.08`, `presence_penalty = 0.08`, and `llama_sampler_init_dry` (`multiplier = 0.8`, `base = 1.75`, `allowed_length = 2`, `window = 512`).
- **Smarter defaults & prompt:** `temperature = 0.62`, `min_p = 0.12`, `repeat_penalty = 1.14`, and a coreference-focused system prompt.
- **Persistent Story Bible (`Studio`):** Collapsible pinned card (`Characters & pronouns`, `Setting & location`, `Key objects & facts`) injected into every generation and continuation.
- **Scene-by-Scene `Next Beat` continuation:** Generates focused story beats and stitches cleanly.
- **Real-Time Loop Guard (`StoryCoherenceGuard`):** Detects repeated sentences, trailing 4–12 word phrase loops, and 5-word n-grams repeated 3+ times; stops generation early and trims cleanly.

## Verification Performed
- `bash native/build_bitnet_android.sh`: Built `libbitnet_jni.so` (`3.57 MB` in APK, all 4 `LOAD` segments `0x4000` aligned, 8 exported JNI symbols, no `libc++_shared.so`).
- `./gradlew :app:testDebugUnitTest --tests com.example.StoryCoherenceGuardTest`: Passed.
- `compile_applet` & `./gradlew :app:assembleRelease`: Succeeded (`BUILD SUCCESSFUL`).
- `zipalign -c -P 16 4 app/result/story_model.apk`: Passed (`ZIPALIGN_16K=OK`).
- `apksigner verify --verbose --print-certs`: Verified V2+V3 signature (`CN=StoryPLE Dev, O=StoryPLE, L=Siliguri, ST=WB, C=IN`).
- APK contents check: `42.36 MB`, strictly `arm64-v8a`, uncompressed `.so` files (`compress_type=0`), zero bundled model weights.
- On-device runtime testing (downloading the 1.19 GB BitNet `ggml-model-i2_s.gguf` or 731 MB LFM2 model, ML Kit offline pack, switching engines, and airplane-mode generation) still needs to be verified on an `arm64-v8a` Android phone.
