# Audio-first plan (0.12)

The goal: one app to talk to for everything, that works without a network and gets to know its user.

## Principles

1. **Recording comes first.** It's one press from anywhere and never waits for a model, a download or
   a question. Only the user ends it.
2. **Results before polish.** Tasks and reminders are saved first, then the clean text is written.
3. **The model reads, code decides.** Models only copy phrases such as "कल सुबह 10 बजे"; code works
   out the date. Each request to a model does one thing.
4. **Nothing hidden.** Everything saved is listed, linked to its source and can be deleted.

## Model choice

Tested on a PC through the app's own native code, with four English, Hindi and mixed voice notes, one
with corrections, and separate prompts for rewriting, chat, saving, photos and Thai phrases.

| | Gemma 4 E2B | Gemma 4 E4B |
| --- | --- | --- |
| Speed on the test PC (4 cores) | 10 to 12 tokens/s | 5 to 6 tokens/s |
| Tasks and times | Found all, times right, one false task (a run already done) | Found all, one time wrong |
| Rewriting English | Very good | Very good |
| Rewriting mixed Hindi and English | Turns some English words into Hindi | Keeps the mix better |
| Using remembered facts | Mostly | Reliably |

**Recommendation: Gemma 4 E2B**, with E4B for those who prefer better writing over speed. For speech,
**Whisper Large v3 Turbo**. On seven recorded Thai sentences it got about 13% of characters wrong,
mostly similar-sounding spellings, so Thai is good for the gist but not word for word.

## Thai and other languages

The speech and chat models already contain these languages, so adding one costs no download. Choosing
only the languages one speaks matters: Whisper then picks between those instead of a hundred. The
voice that reads Thai aloud is Android's own and has to be installed once while online.

## Known limits

- Speed, memory use and battery haven't been measured on a phone yet.
- Hindi and English mixed within a sentence is the hardest case for speech recognition.
- Facts about the user are sometimes trivial or wrong, hence the list to correct them in.

## Later

- Reading recordings out as they're transcribed, for live translation between two people.
- Repeating reminders.
- Searching across recordings by meaning rather than by shared words.
