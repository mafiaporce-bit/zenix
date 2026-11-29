# ZENIX v2.98 — assistant follow-up update
Base: Claude's v2.98 source export, commit 936aa0f. This is a changed-files ZIP, not an
APK and not a replacement repository. The base's orb, native code, voice fingerprint,
permissions, build numbering, workflow and signing are unchanged.

## Apply to Claude/GitHub
On a branch of the matching v2.98 repo, copy the included app/ and tests/ paths to
their matching locations. Only app/src/main/assets/index.html is a replacement;
the follow-up helper and two test files are new. If the repo is newer, have Claude
merge the changes from index.html rather than overwrite that file. Keep the repo's
existing app/zenix-debug.keystore in place. The text export didn't include that
binary; this update neither changes nor supplies a signing key.

## Try it in ZENIX Chat
1. Type: Follow up: ZENIX: test offline voice on the phone
2. Type: Show my follow-ups
3. Close and reopen the app. Type: What am I waiting on?
4. Type: Complete follow-up 1 (use the number shown for your actual entry).
5. Type: Show my follow-ups. The completed item should no longer appear.

These typed commands use local storage, work without a model key, and don't
schedule notifications, monitor email or run in the background. Follow-up messages
are excluded from automatic chat context sent to Claude, OpenRouter and ElevenLabs.
The project follow-up list is separate from the older tool-driven lists. It is
not shared across devices. The Claude/OpenRouter prompt also asks ZENIX to report
verified results, say exactly what is blocked and avoid promising work it cannot do.

## Verification
Run `node --test tests/*.test.mjs` in your repo. This update was checked against
the actual typed Chat handler with stubbed app dependencies, including save,
reload, complete, locked access and exclusion from cloud chat context. Source
checks passed except for the pre-existing missing signing file in the text export.
A full Android build, on-phone test and live provider test have not been run.
