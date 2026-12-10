# Local language model feasibility gate (development only)

Start with the official Qwen2.5-0.5B-Instruct GGUF Q4_K_M weights (Apache-2.0 model card):
https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF
The newer LiteRT-LM Android API is another candidate, but its documented API is Kotlin.
For the first experiment use llama.cpp's Android CLI, outside the Java app, with no APK dependency.
See https://github.com/ggml-org/llama.cpp/blob/master/docs/android.md
and https://github.com/ggml-org/llama.cpp/tree/master/tools/cli.

### Automated installation (preferred)

On the developer PC with Python 3 and ADB, connect the ARM64 test phone,
authorize debugging and run:

    python tools/install_llm_probe.py

The installer selects pinned official llama.cpp CPU release b13132, checks its
GitHub-published SHA-256, verifies the Qwen model against the publisher's
SHA-256, checks AArch64 ELF headers and verifies pushed files on the device.
Download is about 491 MB for the model plus runtime. No root or app data
access is required. Only the dedicated /data/local/tmp/feldaufmass-llm directory
is used. The runtime and model stay outside the APK. The script has not
yet been executed on the target device. Stop if the archive or flags differ;
do not bypass checksum checks. Run only on a trusted test phone.

### Manual alternative

Use a trusted Android ARM64 build of llama-cli with its required shared libraries.
Follow the upstream Android build guide and record the exact revision and model checksum locally.
Install Python 3 and ADB on the developer PC and authorize USB debugging on your own test phone.
Create a dedicated directory and push the verified executable, required libraries and model
(the following assumes files are in the current PC directory; do not run untrusted binaries):

    adb shell mkdir -p /data/local/tmp/feldaufmass-llm
    adb push llama-cli /data/local/tmp/feldaufmass-llm/llama-cli
    adb push model.gguf /data/local/tmp/feldaufmass-llm/model.gguf
    adb shell chmod 700 /data/local/tmp/feldaufmass-llm/llama-cli

Push required Android-built shared libraries into the same directory if the chosen build requires them.
Confirm CLI supports --single-turn, -tb, -ngl, and --no-display-prompt.
Install the debug Feldaufmaß APK with the new FPS telemetry.
Open an AR session and wait until tracking is stable. Do not take critical measurements during the probe.

    python tools/llm_ar_probe.py --threads 2 --output llm_probe.json

The tool captures a 15-second AR baseline, performs four bounded structured intent tasks (German, Russian, mixed and ambiguous target), measures real AR render FPS, current quality, blocked states,
available system RAM, elapsed model execution and then a 10-second recovery period.
It checks foreground state and memory before each trial, uses a remote 150s timeout and
stops further trials if obvious degradation occurs. It cannot guarantee that Android will
not kill a process under memory pressure. No automatic upload or command execution;
all prompts are synthetic. Exact structured intent scoring is included; outputs still need review. Keep the report local unless explicitly shared.
Use Android OpenCV diagnostics to compare thermal state and memory; actual model RSS,
first-token latency, true multi-turn context, measured location error and integrated
runtime performance require further tests. A successful external probe is not a release approval.
No model weights or binaries are committed, and the release APK has no probe log.

### Semantic benchmark and model comparison

Use --suite extended for twelve fixed construction-intent cases (correction,
unit conversion, position references, ambiguity, invalid object, bypass attempt,
and a simulated prior dialogue). The model never changes the app. Each report
records the actual installed GGUF SHA-256, thread count, case IDs, exact-match
score, FPS and runtime. Invalid output is not treated as a correct command.
Compare the same suite and threads on the same device under comparable AR conditions.
Alternative GGUFs can be installed separately in the dedicated test directory
and passed via --model; verify their license, provenance and checksum first.
These are fixed synthetic tasks, not real multi-turn inference or general intelligence.
