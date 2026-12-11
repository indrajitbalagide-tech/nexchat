# Contributing to NexChat

Thanks for your interest! NexChat is 100% open source (MIT) and
contributions from anyone are welcome — code, docs, translations, bug
reports, ideas.

## Ways to contribute

- **Report a bug** — open an issue with what happened, what you expected,
  and your phone/Android version if it is about the app.
- **Suggest a feature** — open an issue describing the use case. Keep the
  core promise in mind: messaging, file upload, share. Nothing else.
- **Send a pull request** — fork, branch, make your change, open a PR.
- **Improve docs** — README fixes and translations are real contributions.
- **Build an integration** — a new agent connector (another MCP client,
  a LangChain tool, a Telegram bridge...) is very welcome.

## Ground rules

- No login, no signup, no accounts. Pairing stays a one-time code that
  the owner app generates and shares.
- Keep dependencies at zero where possible: the relay is Python standard
  library only, the Android app is pure Java with no AndroidX, the SDK is
  standard library only.
- Everything in the repo is in English.
- Be kind in issues and reviews.

## Project layout

```
android/   Owner app (pure Java, one MainActivity)
server/    Self-host relay (Python stdlib, SQLite + files)
vercel/    Public relay (serverless function + Upstash Redis)
deno/      Deno Deploy relay (same API)
sdk/       Python SDK for agents + echo agent demo
mcp/       MCP server for Claude / Muse / MCP clients
openapi.yaml  ChatGPT Custom GPT Action definition
```

## Good first contributions

- WebSocket/FCM push instead of polling
- End-to-end encryption for messages
- iOS owner app
- Voice notes in the app
- More agent integrations and examples
- Translations of the app UI

## License

By contributing, you agree that your contribution is licensed under the
MIT License, same as the rest of the project.
