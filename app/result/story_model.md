# StoryPLE — Offline Multilingual Story App (`arm64-v8a`)

## Output Artifacts
- **APK:** `app/result/story_model.apk` (`38.73 MB`, release-signed V2+V3, 16 KB page-aligned, `arm64-v8a` only, Android 7.0+ / API 24–37)
- **Signing Keystore:** `app/result/storyple_temp.jks` (gitignored; alias `storyple_temp`, `CN=StoryPLE Dev, O=StoryPLE, L=Siliguri, ST=WB, C=IN`, 25-year validity)
  - Certificate SHA-256: `932994b8d0d357d0e0af5bfbf285773447692473b7d732a55077e5d11a52d56e`
  - Note: if an older build signed with a different key is installed, uninstall it once before installing this APK.
- **Native Libraries (uncompressed, 16 KB aligned):**
  - `lib/arm64-v8a/libtranslate_jni.so` (`15.60 MB` — Google ML Kit on-device translation engine; language packs downloaded on demand)
  - `lib/arm64-v8a/liblfm2_jni.so` (`5.11 MB` — `llama.cpp` LFM2 inference engine)
  - `lib/arm64-v8a/libstory_jni.so` (`0.43 MB` — legacy pure-Rust Gemma 4 E2B engine preserved)
- **Package ID:** `com.aistudio.storyple.krvxqm`

## Architecture & Key Features
- **External GGUF Model Loader (zero weights bundled in APK):**
  - Open **Models** inside the app to either:
    - Download `LFM2-1.2B-Q4_K_M.gguf` (`~731 MB`) from HuggingFace with live progress bar, MB downloaded/total, cancel, and retry/resume (never auto-downloaded on startup), OR
    - Import a local `.gguf` file via Android SAF (`ACTION_OPEN_DOCUMENT`), copied privately into `context.filesDir/models/`.
  - Displays an **Offline Model Ready** badge once validated on disk.
- **Offline Pivot Translation (`com.google.mlkit:translate:17.0.3`):**
  - Story Language selector right above the prompt box in **Studio** and full pack management in **Settings**.
  - Supports English (default, built-in), Hindi, Bengali, Tamil, Spanish, French, German, Arabic, Japanese, Korean, and Portuguese.
  - Non-English stories translate locally (`prompt -> English -> LFM2 -> target language`), with **Show original English** toggle in the reader header.
- **LFM2 Story Generation Settings (`llama.cpp`):**
  - Creative fiction system prompt with pure prose output.
  - Defaults: `temperature = 0.7`, `min_p = 0.15`, `repeat_penalty = 1.05`, `ctx_size = 1024` (toggleable to `2048`).
  - Strips stray control tokens (`<|im_start|>`, `<|im_end|>`, `<|startoftext|>`, `<|endoftext|>`) before display/translation.
  - Clear pipeline stages: `Translating prompt…`, `Writing story…`, `Translating story…`.
  - Runs inference and translation off the main thread (`Dispatchers.IO`).

## Verification Performed
- `./gradlew :app:assembleRelease`: Succeeded (`BUILD SUCCESSFUL`).
- `zipalign -c -P 16 4 app/result/story_model.apk`: Passed 16 KB page alignment; all `.so` files stored uncompressed (`compress_type=0`), strictly `arm64-v8a`.
- `apksigner verify --verbose --print-certs app/result/story_model.apk`: Verified V2 + V3 release signature (`CN=StoryPLE Dev, O=StoryPLE, L=Siliguri, ST=WB, C=IN`).
- APK content inspection: Zero `.gguf`/model `.bin` weights bundled (`38.73 MB` total, only `DebugProbesKt.bin` present).
- On-device runtime check (one-time `.gguf` download/import, ML Kit pack download, and airplane-mode generation) still needs to be tested on an `arm64-v8a` phone.
