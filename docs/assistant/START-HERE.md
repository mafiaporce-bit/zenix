# ZENIX v2.98 personal assistant update

This cumulative changed-files ZIP replaces the earlier ZENIX update ZIPs.
Base: Claude's v2.98 source export at 936aa0f. Copy the included app/, tests/,
scripts/ and openai-relay/ paths to their matching locations in a **private test branch**.
If your live branch is newer, merge rather than blindly overwriting files.
Keep the original signing key. This is source code, not an APK. Nothing has
been installed, published, connected to an account or sent.

| Ask or tap | What ZENIX does |
|---|---|
| What do I need to know before duty? | Show saved current/next shift, overlaps with visible calendars, and today's pending ZENIX reminders. On demand, offline. |
| If nobody replies by the deadline | Start a Gmail conversation watch and enable the no-reply option in its confirmation. Only a successful final check can suggest a follow-up draft. |
| Where did I leave off with MotionBox? | Recall a project checkpoint you saved: tested build, blocker, next verification step. |
| Check payment or refund details | Select a Gmail result and approve reading its short preview. Review possible dates/amounts and their source text. Set a local reminder only if you choose. |
| Ask GPT: … | Review the exact prompt and send it to OpenAI via your own HTTPS relay, with no OpenRouter. Requires one-time relay setup. |
| Did the school reply? | Searches the inbox with your read permission; pick a matching email to show its subject, sender and date in a private Chat card. Open the thread in Gmail if wanted. A search match isn't proof it answered a particular question. |
| Watch for a reply from the school until Friday | Search, pick the thread and approve the deadline. The existing one-shot watch checks that thread until the first new inbox match or deadline. |
| What's on my calendar tomorrow? / When am I free tomorrow? | Reads calendars visible and synced on this Android phone. Displays the agenda or gaps of 30+ minutes, and offers to show that result in Chat. Does not edit an event. |
| Active tasks | Review or cancel Gmail watches, ZENIX reminders, scheduled routines and internet-condition checks. Alarms owned by a separate clock app are managed there. |
| Draft an email / Prepare a calendar invite | Review the exact form locally before opening the external composer. You still press Send or Save there. A composed Gmail response may not join the original thread. |
| Remember preference: … / Remember project ZENIX: … / Note for now: … | Manage private local entries with separate retention. Show, correct and forget entries explicitly. These entries aren't injected into model prompts. |
| Private voice | Runs the existing downloaded on-device speech model. The orb listens only when the local mic reports listening. Review the request on screen; speaking alone does not send or schedule anything. |
| Find invoice in Drive | Connect Google Drive then search filename prefixes. ZENIX reads metadata and opens only the file you tap; it does not download or modify files. |

**Setup and testing:** Start with PHONE-ACCEPTANCE.md. Run the local
verification script on the test branch and build using your existing signing
setup. Gmail and Drive require separate Google scopes and API configuration;
Calendar reads the phone's synced calendars. Private voice needs microphone
permission and the local Hey ZENIX model. The feature guides give exact steps. See OPENAI-DIRECT.md to deploy your relay.
The OpenAI API key is stored on that server, never in this APK.
Android may delay background checks.

**Verification:** JavaScript tests, executable Java logic cases, source
syntax, manifest, and safety-boundary checks were run. The Android SDK/Gradle
and private APK signing file were not available here, so actual sign-in,
phone mic and background notifications are pending on-device verification.
