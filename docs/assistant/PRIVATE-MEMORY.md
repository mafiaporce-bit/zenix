# ZENIX private memory

Type one of these in Chat:

- `Remember preference: Keep answers short`
- `Remember project ZENIX: Keep email read-only`
- `Note for now: Try the signed APK`
- `Show my memories`
- `Correct memory #1: Keep routine replies brief`
- `Forget memory #1`

Project and preference entries stay in this app's local profile until deleted. Temporary notes have IDs such as `#T1`, live only in the current app/browser session, and expire after 24 hours at most. A session reload may retain notes, while closing the app/browser session can discard them sooner. The memory list shows IDs for corrections and removals. Old entries in ZENIX's existing Memory settings are separate and were not migrated or changed.

The new private notes are never copied into Chat history or sent to a language model automatically. They are excluded from ZENIX's export/restore. They do not sync, and the local profile is not an encrypted vault. If you paste a private note into an ordinary cloud-model chat, it will be sent normally. Opening or viewing private memory is blocked in a hidden view or while Android reports the device locked.

Test: use the commands above, verify that a temporary note and a project decision appear separately, correct the first permanent entry, forget it, and verify it is absent from both the list and Chat history. Also test hidden/locked behavior on a signed device build.
