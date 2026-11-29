# Private voice for Assistant tasks

On a signed Android ZENIX build, choose **Private voice** on the Talk screen.
ZENIX uses the existing **Hey Zenix** on-device speech model. Download that
model in Settings first and allow Android microphone access. This path is
separate from the normal conversation microphone: it does not start ElevenLabs,
Deepgram, an online recognizer, or a model call. It does not store the recognized
sentence or display it on the Talk screen.

Try **“Show my active tasks”**, **“Search Gmail for school”**, or **“Watch for
a reply from the school until Friday.”** It also supports **“What’s on my calendar tomorrow?”** and **“Find invoice in Drive.”** After recognizing a supported command,
ZENIX shows **Open for review**; tap it to proceed to the corresponding native
panel. The Gmail watch still needs a thread selection and the existing
on-screen confirmation. Voice cannot start/cancel a watch, send mail or create an
event directly. Generic Talk mode may use the configured conversation or
speech providers and is unchanged.

The existing orb design is unchanged. It displays the listening state only
after the local microphone reports it actually started and returns to idle
after recognition, cancellation, timeout or backgrounding. Private voice
requires the unlocked, foreground Android app, and discards a pending
request when the app loses focus or the view changes.

Test on a signed Android build: allow the phone microphone, install the
existing local model, speak each supported phrase, verify there is no spoken
or saved transcript and no action before tapping **Open for review**. Start
private voice and then background or lock the app; no pending review should
reappear. Verify that ordinary Talk, wake word and translator still work
afterwards. The JS flow and guards were tested with mock Android callbacks;
the native microphone hand-off has not been exercised here.
