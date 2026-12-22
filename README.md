# Personal AI

An offline, on-device personal assistant for Android. Talk for as long as you like and it
turns the recording into a transcript, a summary, notes, to-dos and reminders. Everything runs
on the phone; the internet is only needed once, to download the models.

## What it does

- **Journal**: records until you press stop, also with the screen off. The audio is saved as you
  speak, so a crash or a flat battery costs at most the last moments.
- **Transcripts** in English, Hindi or a mix, using [whisper.cpp](https://github.com/ggml-org/whisper.cpp).
- **Notes, to-dos and reminders** picked out of each recording by the local chat model and saved
  automatically, each with a link back to its recording. Reminders use real Android alarms.
- **Chat** with a local model through [llama.cpp](https://github.com/ggml-org/llama.cpp), with
  spaces (a named context with its own instructions) and dictation.
- **Sending to other apps**: a recording can be shared to any app, with a shortcut for Wander.

## Models

Downloaded from Hugging Face in Settings, checked against a SHA-256, and kept in app-private storage.

| Purpose | Default | Alternative |
| --- | --- | --- |
| Speech | Whisper Large v3 Turbo (574 MB) | Whisper Small (190 MB): faster, more mistakes in Hindi |
| Chat, notes and tasks | Llama 3.2 3B (2.0 GB) | Gemma 3 4B (2.5 GB): better at finding tasks and times, needs 8 GB+ RAM |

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
