# Zenix changelog

## 2.90

Merged from the v2.90 package (written with ChatGPT on top of v2.72) into the existing app.
The new features were taken. The package's "safety build" changes that switched off things already in daily use were not.

### New
- **Smart Brain** (Settings → Zenix Intelligence, off by default). Picks the quick or the stronger model per question.
  If the chosen brain fails before it has said a word or used a tool, the question goes once to the other brain, when a key for it is saved.
  After a word was spoken or a tool ran nothing is retried, so no action can happen twice. The saved model choice is never changed.
- **Deep Memory**. Recall now also finds words that mean the same ("spouse" finds "wife") and keeps a small index of every saved fact
  with its kind and the day it was saved. Optional (off by default): the brain picks the best-fitting facts; that sends up to 60 saved facts to the brain provider.
  This is word matching plus an optional cloud ranking. It is not an embedding or vector database.
- **Autopilot**. "Remind me … when the internet is back / is gone". Checked in the background about every 15 minutes by Android (it may delay this),
  and every minute while Zenix is open. It only shows a reminder; it never acts by itself. A reminder added while the internet works waits for a real change.
- **Task history**. Every action is recorded as started / came back / error. An action cut off by closing the app is marked interrupted.
  Nothing is replayed or undone automatically.
- **Live Vision**. One still picture (camera or a picked screenshot) is sent to the brain and answered in the chat. No continuous screen watching.
- **Orb 2.0**. Larger sphere, finer silk lines and a dust ring on the main orb; the floating orb over other apps has flowing silver bands and particles.
- **Safer keys**. In the Android app the four API keys are kept encrypted by the phone's key store. Keys from older versions move over by themselves.
- **Alarms and reminders survive a restart** and an app update (they are set again at boot).
- Backups use a stronger lock (old backups still restore). Calendar events report when the calendar did not confirm saving.
  Hours and minutes are range-checked. Typed messages to the ElevenLabs agent queue up instead of replacing each other.
  Web links tapped inside Zenix open in the phone's browser; no other page can load inside the app.

### Kept as it was, on purpose (the package changed these; the owner chose to keep them)
- The signing key, so every new build installs over the old one without losing data.
- The GitHub download link and the in-app update check.
- Direct calls, auto-send after the spoken "yes", search / tap in other apps, voice replies to notifications.
- Alarms and reminders from the lock screen. The existing fingerprint check for private actions on the lock screen stays.
- No confirmation pop-up before every action (the package blocked all actions while Zenix was behind another app).
- The problem diary, the personal prompt and name defaults, backups that include the keys, keys remembered in the browser version.
- The phone's "connected" flag stays unused. It caused the false "offline" bug in v2.55 to v2.62; the Autopilot background check uses a real request instead.

### Not done / limits
- No continuous screen sharing (Android MediaProjection) and no background AI actions.
- Smart Brain uses simple wording rules to judge "hard" questions.
- Nothing here was tested on a real phone by the build; see the test notes in each release message.

## 2.71 – 2.72
Online/offline failover: ears, brain, voice and phone control each look after themselves. Live status screen.

## Opus 5.5 brain choice
- Settings → Brain → Claude now has a third choice: Opus · smartest (claude-opus-5-5), next to Haiku and Sonnet.
- With Smart Brain on and Opus picked, quick questions still go to Haiku so she answers fast; hard ones go to Opus.
- Cost counter uses Opus prices ($4 in / $20 out per million words-pieces).
- The top Settings card now updates straight away when you change the Claude model.

## Weather and internet search on the Claude brain
- New weather tool (Open-Meteo, free, no key): "what's the weather" works on every brain, for Abu Dhabi or any city, up to 7 days.
- If Anthropic refuses Claude's own internet search, searches go through Grok (when a Grok key is saved), otherwise she opens a Google results page. She no longer uses the phone's in-app search box to look things up.
- Check Zenix has a new "Internet search (Claude)" line that shows Anthropic's exact reason when search is refused. The check does not spend a search.

## She finishes her sentences (part 1 of the voice fix)
- Phone voice: each sentence has its own id, so a late "done" signal from an earlier sentence can no longer cut the current one off. Her time limit no longer cuts her off while the phone says she is still talking.
- If the phone voice breaks mid-sentence (often a network voice on weak data), the phone's offline voice says the rest from where she stopped.
- Online and Kokoro voices: if the sound is blocked, errors, stalls for 3.5 s, or is paused by the phone, she tries once more and then the phone voice says the rest of that sentence instead of dropping it.
- "Stop her by voice" is stricter: "pause" and "end" need the listener to be sure of the word, and "stop" must be heard steadily for about a third of a second, so noise or her own voice can't cut her off.
- Live status has a new line: "Last time her voice was cut", with the reason.

## She hears you faster (part 2 of the voice fix)
- Deepgram Flux waits at most 3 s (was 4 s) for the end of a sentence before handing it over.
- On a connection that keeps dropping, she retries the faster online ears every 25 s at most (was up to 60 s), and as soon as the cloud brain answers she knows the internet works and tries the online ears right after she finishes speaking.
- Live status has a new line: "How fast she hears you": the wait after your last word for the last sentence and on average, which listener heard you, and how long the phone listener took to start.

## "Hey Zenix" no longer wakes up from ordinary talk
- Dropped the sound-alikes that ordinary speech kept turning into ("zen next", "zen x", "zen ex", "Xanax").
- New "How easily she wakes up" setting in Settings → "Hey Zenix": Low, Normal (default), High.
  - Low: only a clear "Hey Zenix" (90% sure) after a quiet moment.
  - Normal: "Hey Zenix" (80% sure) or a very clear "Zenix" on its own (90%), never in the middle of talking.
  - High: the old easy-going rules.
- With music or a video playing, she has to be 5% more sure.
- A name squeezed out of a tiny blip of sound, or dragged out of a long one, is ignored.
- Settings → "Hey Zenix" and Live status show the last wake-up (what she heard, how sure) and the last one she ignored, with why.

## Spotify really plays, and a greeting when you call her
- "Play Bruno Mars" asks Spotify for that artist; "play Uptown Funk by Bruno Mars" asks for that song.
- She watches Spotify's player: if it's still quiet, she asks the player again, then (with "Control other apps" on) presses Play or taps the first song.
- She only says "Playing …" when music is really playing, and names the song that started. If it didn't start, she says so.
- When you call her ("Zenix" / "Hey Zenix"), she says "Hey master, it's Friday night." (the real day and morning / afternoon / evening / night, Dubai time), then listens. Not while music is playing. Switch: Settings → "Hey Zenix" → Greet me when I call her.

## My voice: she knows it's you
- New Settings → My voice: download the voice fingerprint (about 13 MB, once), then read three sentences. Everything stays on the phone; the recordings become numbers and are thrown away.
- Only wake for my voice: "Zenix" from a friend or the TV is ignored ("not your voice" shows in Last ignored).
- Interrupt her by talking: when your voice is heard for about a second while she talks, she stops and listens. Her own voice and other people's don't count. Works even with "Stop her by voice" off.
- How strict: Relaxed / Normal / Strict. The bar is learned from how alike your own three recordings are.
- Test my voice, Record again, Delete. Live status shows the last voice check (how much like you, and what was needed).

## Test branch: morning screen, Gmail stays connected, wake fix, signing key hidden
- New Morning tab (and it opens by itself the first time you open Zenix between 5 am and noon, once a day; can be switched off): greeting, weather, next duty from your rota, Gmail watch status, today's calendar, new messages (counts only), where you left off, and an Ask Zenix box.
- Gmail panel stays connected: after the first Connect, it signs back in quietly each time you open it. Typing "search Gmail", "check my email" or "search Gmail for school" opens it too.
- "Hey Zenix" on Normal needs about 68% (was 80%, which missed real calls at 72%), and the name is measured as a whole ("zen ix").
- The signing key is no longer in the repo: builds restore it from the hidden ZENIX_KEYSTORE_B64 secret and fail if the APK isn't signed with the usual key.
- Morning: new "Email" card shows only how many unread inbox emails came in the last 24 hours (no sender or subject reaches the page or the AI); if Gmail isn't connected it offers Connect Gmail. Chat names in the messages card are cleaned ("OFFICIAL MEMO (1)"), and all-day calendar items read "All day: …".
- Black screen: if the screen engine crashes, Zenix rebuilds her screen instead of staying black; when you come back to her and the page is blank, it reloads. Live status has "Screens opened lately" (which screens opened and every "Hey Zenix" wake-up), to find the cause.

## Maps work again
- The map inside Zenix now uses Esri's free dark map with labels (CARTO started asking for an API key, so the map showed "API KEY REQUIRED"). If Esri ever fails, standard OpenStreetMap (darkened) takes over by itself.
- The map no longer appears on the Morning screen; it shows in Talk and Chat.

## Live mode (Gemini Live), part 1
- New optional Live mode: a live voice call with Google's Gemini (model gemini-3.8-live). She hears and speaks in one stream, so replies are fast and you can talk over her. Claude stays the brain for typed chat and whenever Live mode is off.
- Turn it on with the "Live mode" switch on the Talk screen or in Settings → Live mode, where the Gemini key is saved (in the phone's key store; the page never hands the key over).
- In a Live call she can use the same phone tools (alarms, calls, messages, maps, weather…) with the same safety rules, and Google Search for fresh facts.
- The call reconnects by itself when Google closes a line (about every ten minutes), ends on "bye" / "stop", when you tap End chat, or after 40 quiet seconds, and its cost is added to the cost counter.

## Live mode (Gemini Live), part 2
- Safety check done by the phone itself on a Live call: a message (or a reply from a notification) is held the first time, she reads back who it goes to and the exact words, and it is sent only after a clear "yes" said after the read-back. Different words than the ones read back are held again. A call is made when you said "call", or said yes when she asked; emergency numbers are never held.
- Settings → Live mode (now in the everyday list): choose her Live voice (Kore, Aoede, Leda, Zephyr, Puck, Charon), "Let me talk over her" (turn off if she hears herself from the speaker), how long a quiet line stays open (20 / 40 / 90 s), Test key and Remove key.
- Cost counter for Live chats (minutes and about how many dollars, plus the last chat). No Live chat runs longer than 30 minutes.
- Check Zenix has a "Live mode (Gemini)" line, and Live status has a "Live mode" row (on a chat or not, last chat, cost, how many actions were held for a yes).
