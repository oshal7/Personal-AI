# Personal AI

An offline, on-device personal assistant for Android that you mostly talk to. Speak for as long as
you like and it turns that into clean text, a summary, notes, to-dos and reminders. Ask it questions
by voice, text or photo. Everything runs on the phone; the internet is only needed to download the
models.

The thinking behind the current design is in [docs/audio-first-plan.md](docs/audio-first-plan.md).

## What it does

- **Record** from the button in the middle of every tab. It keeps going, also with the screen off,
  until you press stop. The audio is saved as you speak, so a crash costs at most the last moments.
- **Quick Talk** starts recording from outside the app: a side button, the assistant gesture, a
  Quick Settings tile, a widget, a launcher shortcut or a headset button. See Settings, Quick access.
- **Refined text**: each recording is rewritten without filler words, repetitions and false starts.
  The original transcript is one tap away.
- **Notes, to-dos and reminders** are picked out of each recording and saved, with a link back to it.
  Reminders use real Android alarms.
- **Ask** by voice, text or photo. Spoken questions get spoken answers. "Remind me to…", "note
  that…" and "remember that…" create the item right there. Photos and text can be shared to it from
  other apps.
- **Memory**: lasting facts about you are learned from recordings and used in answers and ideas. See,
  correct or switch this off in Settings.
- **Languages**: English and Hindi to start with. Add or remove Thai and two dozen others in
  Settings, with no extra download.
- **Sending to other apps**: a recording can be shared to any app, with a shortcut for Wander.

## Models

Downloaded from Hugging Face in Settings, checked against a SHA-256, and kept in app-private storage.

| Purpose | Recommended | Alternatives |
| --- | --- | --- |
| Speech | Whisper Large v3 Turbo (574 MB) | Whisper Small (190 MB): faster, many more mistakes outside English |
| Everything else | Gemma 4 E2B (3.4 GB with photo support) | Gemma 4 E4B (5.2 GB): writes a little better, half as fast, needs 12 GB of memory |

## Building

Needs JDK 17, Android SDK 36, NDK **29.0.13113456** and CMake **3.31.6**.

```sh
git submodule update --init --recursive
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

The app needs an **arm64-v8a** phone. Speech recognition also needs a processor with the
dot-product and half-float instructions (most phones since about 2018); without them the app still
records and plays back.

CI builds an APK on each push to the branches listed in `.github/workflows/build-apk.yml`.

## Structure

```
app/        Compose UI, Room database, repositories, services. No native code.
llama/      llama.cpp behind JNI, for text generation.
whisper/    whisper.cpp behind JNI, for speech recognition. Links its own ggml statically so it
            can't clash with the one llama.cpp ships.
```

How a recording is processed, all under `app/src/main/java/com/personalai/app`:

1. `service/RecordingService` writes microphone audio to a WAV file.
2. `service/ProcessingService` runs `journal/JournalProcessor` in the background. Each step is
   saved, so interrupted work continues where it stopped.
3. `audio/SpeechChunker` cuts the audio at pauses and `journal/SpeechToText` transcribes each piece.
4. `journal/InsightExtractor` asks the chat model for labelled lines. The model only copies time
   phrases ("कल सुबह 10 बजे"); `journal/WhenParser` turns them into dates.
5. `journal/TranscriptRefiner` rewrites the transcript, part by part.
6. `assistant/SuggestionMaker` thinks up new ideas for the home screen.

Chats are handled by `ui/chat/ChatViewModel`. `assistant/AssistantContext` adds what's known about the
user and any related notes, and `assistant/AssistantSaver` handles requests to save something.
