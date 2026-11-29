# ZENIX outbound draft review

Type **Draft an email** or **Prepare a calendar invite** in Android Chat.
From a Gmail result, **Prepare email response** prefills a simple Reply-To
or sender and the subject. Check the exact address before approving; complex,
multiple, or self-referencing addresses are left blank. This is a composed
response; the chosen email app may not attach it to the original thread.

Fill in the draft, review the exact recipients, subject/title and content, and
tap **Open email composer** or **Open calendar editor**. The calendar review
also shows the start, end, phone time zone and location. The chooser lets you
select an installed app. Review again there and explicitly tap Send or Save.
ZENIX itself never sends the email or inserts an event. Calendar invite extras
depend on the chosen calendar app; check that the attendees carried over.

Existing assistant email/calendar write tools now open the same review screen
rather than bypassing it. The form doesn't require a Gmail write grant, does
not send content to a model, and discards unapproved fields when the editor
closes or the process dies. Existing unrelated SMS/action controls are outside
this change. The final Send or Save is always done in the other app by you.

Validation: run `node --test tests/draft-approval.test.mjs` and compile/run
`DraftApprovalRulesTest.java` together with `DraftApprovalRules.java`.
On a signed test APK, verify cancel at each stage, no change before Send/Save,
checked recipients for a test message, and permission-denied/locked behavior.
Android intent conventions: https://developer.android.com/guide/components/intents-common
