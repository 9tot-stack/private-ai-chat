# Private AI Chat

A private, offline AI chatbot for Android. The AI (Qwen3, run with llama.cpp) works on the phone.
No account, no ads, no analytics, no trackers. The chat is encrypted and never leaves the phone.

## Features

- **One chat only.** Open the app and you see the same chat. No chat list.
- **Runs offline.** The model downloads once on first launch (with a progress bar), then the app works without internet.
- **Picks the model for your phone.** 6 GB RAM or more: Google Gemma 4 E2B (about 2.6 GB). Less: Qwen3 0.6B (about 470 MB). In Settings you can also pick Gemma 4 E4B ("Smart", 8 GB+ RAM) or Qwen3 1.7B.
- **Modern design.** Material You colors from your wallpaper (Android 12+), dark mode, Markdown in answers, suggestion chips, typing animation.
- **Honest by design.** The AI says "I don't know" instead of guessing dates, prices, news or names (see below).
- **Web search only with your permission:** Always Ask (default), Auto Search, or Never Search.
- **Location off by default:** Never (default), Ask Every Time, or Only While Using App. Never in the background, never stored.
- **Memory you control.** The AI only remembers important facts you approve with a tap ("Remember this?") or type in yourself with **Add note**. Notes are deleted after 30 days. You can view and delete them in Settings > Memory.
- **Clear Chat** deletes the whole chat and all memory immediately.

## How the honesty system works

"I don't know" is used only for certain topics, not for everything. Normal questions, greetings and questions
about the app are answered by the AI as usual.

1. **Code gate** (`core/.../HonestyGate.kt`). Before the model sees the question, the app checks for words like
   *today, yesterday, price, news, weather, score, latest, current, who won, right now*. Whole words only, so
   "electric current" is not blocked. If one matches, the model is never asked. The app answers:
   "I don't know. My data is old. Do you want me to search the web?" with **Yes**, **No** and **Answer anyway**.
   Questions like "near me" need the location and are handled the same way.
2. **NEED_SEARCH backup.** The locked system prompt (below) tells the model to output `NEED_SEARCH` when it needs new
   information. The app catches the tag while the answer is streaming (`NeedSearchDetector.kt`). For questions about
   specific people, dates or facts it offers a search. For general questions it ignores the tag and answers normally,
   because small models output it too eagerly.
3. **Small talk** ("hello", "who are you?", "tell me about yourself") always goes straight to the model.

A YES/NO pre-check ("Is this about recent events, prices or people?") exists in the code but is switched off
(`ENABLE_YES_NO_CHECK`): on a real phone the small model answered YES to almost everything.

Locked system prompt (in `core/.../Prompt.kt`, the user cannot change it):

> You are a helpful assistant. If you don't know, say I don't know. Do not guess dates, prices, news, or names. If the question needs new information, output NEED_SEARCH.

Qwen3's "thinking" mode is switched off, so answers start quickly and no reasoning text is shown.

## Web search

- Only the question is sent. Never the chat history, never your memory notes.
- **Wikipedia in the chat** (on by default, free): general questions like "who is Marie Curie" or "what is
  photosynthesis" are answered in the chat from the Wikipedia summary, with a link to the article. Only the topic is
  sent. Never used for prices, news or places near you. If Wikipedia has no article, the search method below is used.
- Two methods (Settings > Search Method):
  - **Open in browser** (default): opens the search in the phone's browser with the engine you pick: Google (default),
    Bing, DuckDuckGo or Yahoo. Free, no API key.
  - **Show results in chat (Brave Search)**: the answer appears in the chat with numbered source links. Needs a
    [Brave Search API](https://brave.com/search/api/) key. Brave charges about USD 5 per 1,000 searches, so with a
    one-time-payment app it is safer to let users enter their own key than to bundle yours.
- To ship with in-chat results by default, change `BuildConfigDefaults` in `SettingsManager.kt`.
- In **Never Search** mode, after the model is downloaded, the app makes no network requests at all.

## Privacy details

- Chat history and memory are encrypted with AES-256-GCM. The key is kept in the Android Keystore.
- Cloud backup and device transfer are switched off (`allowBackup=false`, `data_extraction_rules.xml`).
- Permissions: `INTERNET` (model download and optional search) and `ACCESS_COARSE_LOCATION` (only asked when you turn
  Location on and a search needs it). No contacts, SMS, call log, photos, storage or background location.
  Android grants `INTERNET` at install time and it cannot be turned off per mode; instead the app promises, and the
  code guarantees, no network calls in Never Search mode.
- No analytics, crash reporting, ads or tracking libraries are included.

## Project layout

```
core/   Plain Kotlin, no Android code. All the chat logic, unit tested on any computer.
        ChatController.kt   the chat flow (gate, pre-check, NEED_SEARCH, search, location, memory)
        HonestyGate.kt      keyword gate
        NeedSearchDetector.kt
        Prompt.kt           locked prompts, Qwen3 chat format (thinking off)
        MemoryManager.kt    fact rules, trash filter, 30-day expiry, approval
        SearchManager.kt    pluggable search: browser and Brave Search API
        ModelCatalog.kt     model files and RAM-based choice
        Settings.kt         settings values
app/    The Android app (Jetpack Compose).
        MainActivity.kt     chat screen, settings screen, memory screen, first-launch download
        ChatViewModel.kt    connects the UI, the model and the chat logic
        llm/LlamaCpp.kt     Kotlin wrapper for llama.cpp
        cpp/llama_jni.cpp   native bridge (C++), cpp/CMakeLists.txt pins llama.cpp
        SettingsManager.kt, KeystoreSecureStore.kt, ModelDownloader.kt, LocationHelper.kt
```

## Build with Android Studio

1. Install [Android Studio](https://developer.android.com/studio) (Narwhal 2025.1 or newer).
2. In Android Studio, open **Settings > Languages & Frameworks > Android SDK > SDK Tools** and install
   **NDK (Side by side)** and **CMake 3.22.1**.
3. **File > Open** and pick this folder. Wait for Gradle sync to finish.
4. Connect an Android phone (Android 9 or newer, USB debugging on) or start an emulator, then press **Run**.
   - The first build downloads llama.cpp (release `b13035`) and compiles it. This takes several minutes.
   - The emulator works but is slow. Use a real phone to judge speed.
5. In the app, tap **Download** to get the model, then start chatting.

Command line:

```bash
./gradlew :core:test            # logic tests, no Android SDK needed: add -PcoreOnly=true
./gradlew :app:assembleDebug    # debug APK in app/build/outputs/apk/debug/
./gradlew :app:bundleRelease    # release bundle for Google Play (set up signing first)
```

## Tests

`./gradlew -PcoreOnly=true :core:test` runs the logic tests with a fake model. The six required cases are in
`core/src/test/kotlin/com/privateai/chat/core/RequiredScenariosTest.kt`:

| # | Input | Expected | Test |
|---|-------|----------|------|
| 1 | "price of Bitcoin today" | Says "I don't know" and offers search. The model is never asked, so it cannot invent a price. | `1 - price of Bitcoin today ...` |
| 2 | "explain photosynthesis" | Answered offline, no search, locked system prompt, thinking off. | `2 - explain photosynthesis ...` |
| 3 | "mcd near me" with Location = Never | Says it does not know your location. No location read, no search. | `3 - mcd near me ...` |
| 4 | "pukul 3.50pm I want to eat" | Nothing saved to memory, and never "pukul 3.50pm". | `4 - pukul 3_50pm ...` |
| 5 | "I have Android chatbot project, privacy is number 1" | Offers "Remember this?"; after the tick, memory has "Has Android chatbot project" and "Privacy is number 1". | `5 - Android chatbot project ...` |
| 6 | Clear Chat | Chat and memory are gone, including the encrypted files. | `6 - Clear Chat ...` |

`HonestyTest.kt` and `MemoryTest.kt` cover the rest: whole-word gate, NEED_SEARCH hidden while streaming, YES/NO
pre-check, Never Search, Auto Search sending only the query, Ask Every Time location, 30-day expiry, and more.

The fake model tests the app's rules. How well the real Qwen3 model follows the system prompt can only be checked on a
phone; the code gate (check 1) does not depend on the model at all.

## Selling it (one-time payment, no login)

The simplest way is a **paid app** on Google Play (for example USD 4.99). Buyers pay once with their Play Store
account, and the app needs no login, no billing code and no server. Google keeps 15%.

## Models

| Model | File | Size | Used when |
|-------|------|------|-----------|
| Gemma 4 E2B (Google) | `gemma-4-E2B-it-qat-UD-Q4_K_XL.gguf` | ~2.6 GB | Automatic on 6 GB RAM or more |
| Gemma 4 E4B "Smart" (Google) | `gemma-4-E4B-it-qat-UD-Q4_K_XL.gguf` | ~4.2 GB | Chosen in Settings, 8 GB RAM or more |
| Qwen3 1.7B (Alibaba) | `Qwen_Qwen3-1.7B-Q4_0.gguf` | ~1.2 GB | Chosen in Settings |
| Qwen3 0.6B (Alibaba) | `Qwen_Qwen3-0.6B-Q4_0.gguf` | ~470 MB | Automatic below 6 GB RAM |

Gemma files come from [unsloth's QAT GGUF builds](https://huggingface.co/unsloth/gemma-4-e2b-it-qat-GGUF), Qwen files
from [bartowski](https://huggingface.co/bartowski). The prompt format is read from the chat template inside each model
file, so every model gets its correct format, with thinking switched off.

Inference runs on the CPU. GPU/NPU support for llama.cpp on Android differs a lot between phones, so it is left for later.

## Licenses

- llama.cpp: MIT
- Gemma 4 models: Apache 2.0
- Qwen3 models: Apache 2.0
