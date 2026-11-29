# Direct OpenAI in ZENIX

In Android Chat, type **Connect OpenAI** to configure the relay. Then type
**Ask GPT: Help me plan a handover checklist** (or **Ask OpenAI:**). The native
review screen shows the exact editable prompt and the server it will go to.
Nothing is submitted until you tap **Send this prompt to OpenAI**. The answer
returns to a private temporary Chat card, not to Claude or the chat transcript.

The small relay in `openai-relay/server.mjs` calls OpenAI's
`https://api.openai.com/v1/responses` directly. It does not call OpenRouter or
change your existing Claude routing. It sends only the approved text, with
`store:false`, no tools, no ZENIX chat history, no private memory and no app
data. Each ask is independent. `store:false` disables stored Responses for
retrieval; it is not a promise of zero provider retention.

## Set up the relay on a server you control

1. Use a recent Node.js LTS with built-in fetch. Put your OpenAI project API key
   in the host's secret manager as `OPENAI_API_KEY`, and set `OPENAI_MODEL` to an
   available Responses API text model for that project. Generate a separate
   32+ character URL-safe random `ZENIX_DEVICE_TOKEN`, e.g.
   `node -e "console.log(require('node:crypto').randomBytes(32).toString('base64url'))"`.
   Set it as a server secret. Never paste your OpenAI API key in ZENIX, commit it to
   GitHub, or send it in a chat.
2. Run `node openai-relay/server.mjs` behind your host's HTTPS front end or
   a local HTTPS reverse proxy. The default bind is `127.0.0.1:8787`.
   Forward only POST `/v1/zenix/ask` and do not log request bodies or
   Authorization headers. If your host needs a custom bind, set `PORT` and
   `HOST` in the private service environment; do not expose raw HTTP ingress.
3. In ZENIX, enter `https://your-domain/v1/zenix/ask` and the device token,
   not the API key. Keep the endpoint and token confined to the phone,
   rotate the token if shared or lost, and delete it via **Forget connection**
   if needed. Use only a relay you control because it sees the prompt.
4. On your signed test APK, send one harmless test prompt. Then test a wrong
   device token and a cancelled review. Set limits in your OpenAI project.
   The relay also caps inputs, output tokens, simultaneous calls, and calls
   per minute/day. Its counters reset when a service restarts and are not
   a hard billing cap across multiple instances.

OpenAI API billing is separate from ChatGPT, and ZENIX does not gain access
to the ChatGPT app's chats or subscription. This bundle includes source,
not a deployed relay or live account connection.

References: [Responses API](https://developers.openai.com/api/reference/resources/responses/methods/create),
[API key safety](https://help.openai.com/en/articles/5112595-best-practices-for-api-key-safety),
[Separate API billing](https://help.openai.com/en/articles/9039756-managing-billing-for-chatgpt-and-the-api-platform).
