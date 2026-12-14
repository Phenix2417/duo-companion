# Duo Companion

Dual-screen helper for the Retroid Pocket Duo:

- **Top screen:** any emulator you pick.
- **Bottom screen:** reads the top screen and translates dialog with Claude, plus game info and strategy answers (Claude with web search).

## Install
Download `DuoCompanion.apk` from the **Releases → Latest build** page on the Duo and install it.
Every push to `main` rebuilds it.

## First run
1. Open Duo Companion, paste your Anthropic API key (console.anthropic.com → API keys).
2. Pick the target language, which part of the screen to read, and your emulator.
3. Tap **Start on both screens**. The emulator opens on top, the companion on the bottom.
4. Tap **Translate** (or switch on **Auto**). The first time, Android asks to share the screen. Choose **Entire screen**.

## Controls (bottom screen)
- **Translate**: translates what's on the top screen right now.
- **Auto**: watches the top screen and translates new text after it stops changing.
- **Game info**: overview and tips, using the current screen if it's being read.
- **Ask**: type any question. Tick **Screen** to include the current picture.

## Costs
Uses your own API key. Translation defaults to `claude-haiku-5-5` (cheap and fast); guides use `claude-sonnet-5-5` with web search. Both can be changed in Settings.
For Auto mode, raise the minimum seconds and set "Bottom half" to cut down on calls.
