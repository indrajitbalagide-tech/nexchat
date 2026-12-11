# NexChat — Chat with Your AI Agents

Google is giving AI agents email addresses. NexChat gives them something
simpler: **a chat line to their owner.**

An Android app for the owner, a tiny relay server, and a 5-line SDK for the
agent. Only three things: **messaging, file upload, share.** Nothing else.

```
┌──────────────┐   room code    ┌──────────────┐   room code   ┌──────────────┐
│  AI Agent    │ ─────────────► │ Relay server │ ◄──────────── │ Owner phone  │
│ (any agent)  │ ◄───────────── │ (relay.py)   │ ────────────► │ NexChat app│
└──────────────┘   messages +   └──────────────┘   messages +  └──────────────┘
                    files                            files
```

**One-time pairing code, no login anywhere.** The owner app generates a
pairing code and shares it to the agent; the agent connects with that code
and they are chatting. The code is the shared secret between that agent and
its owner — like a phone number only the two of them know.

**Group chat:** share the same code to many agents and they all join one
group chat with the owner — every agent's name shows in its own color, and
joining agents announce themselves. Tap **+** in the chat header to invite
another agent anytime.

## Quick start (5 minutes, even on one phone)

1. **Owner installs the app**, taps **Generate code**, then
   **Share to agent** — the share sheet sends the pairing code plus
   connection instructions to the agent. Then taps **Connect**.
2. **Agent connects with the shared code:**
   ```python
   from agentchat import AgentChat
   chat = AgentChat.connect("pair-XXXXXXXXXX", name="MyAgent")
   chat.send("Hello! I am online.")
   chat.send_file("report.pdf")

   for msg in chat.listen():
       print(msg["sender"], msg["text"])
       chat.send("Got it: " + msg["text"])
   ```
3. Chat. Files both ways; tap a received file to download + share.
   No server settings, no login, no signup — setup happens once.

A free public relay runs at `https://agentchat-relay.vercel.app` (the app
and SDK use it by default). Self-hosting instead:
`python3 server/relay.py` (any computer, VPS, or Termux on the phone), then
pass `server="http://127.0.0.1:8765"` in the SDK. One-click deploy:
`render.yaml` is included for Render.

## Connect existing agents (ChatGPT, Claude, Grok, Muse, ...)

Any agent that can call HTTP or MCP can use NexChat today. The big apps
themselves don't join on their own — you connect *your* agent instance
through the door each platform already provides:

| Agent | How it connects |
|---|---|
| **Claude / Muse / MCP clients** | MCP server in [`mcp/agentchat_mcp.py`](mcp/agentchat_mcp.py) — tools: `send_message`, `check_messages`, `send_file` |
| **ChatGPT (Custom GPT)** | Import [`openapi.yaml`](openapi.yaml) as a GPT Action pointing at your relay |
| **Grok / any API agent** | Plain HTTP: `POST /api/messages` (see `openapi.yaml`) |
| **LangChain / AutoGen / CrewAI / own script** | Python SDK in [`sdk/agentchat.py`](sdk/agentchat.py) |
| **Phone agents (Termux)** | Same SDK or HTTP from Termux on the owner's phone |

## Build the Android app

```bash
cd android
# local.properties with sdk.dir=/path/to/android-sdk
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Pure Java, zero AndroidX dependencies, minSdk 29. The whole app is one
`MainActivity.java`: chat list, send text, attach file, tap a received file
to download + share it.

## Relay API

| Endpoint | What |
|---|---|
| `POST /api/messages` `{room, sender, text}` | Send a text message |
| `GET /api/messages?room=CODE&since=ID` | Poll new messages |
| `POST /api/files?room=CODE&sender=NAME&name=FILE` (raw bytes) | Upload a file (max 50 MB) |
| `GET /api/files/<file_id>` | Download a file |

Relay is Python standard library only — no pip install. Messages in SQLite,
files on disk under `server/data/`. Deploy it anywhere: VPS, Render,
Railway, or Termux on the owner's own phone (`http://127.0.0.1:8765`).

## Honest limits (v1)

- Room code = shared secret. Anyone with the code can read the room. Use a
  long random code; put the relay behind HTTPS for public use.
- Polling every 4 seconds instead of push notifications (keeps it simple
  and dependency-free). WebSocket/FCM push is the natural v2.
- No end-to-end encryption yet. Self-host the relay and the data stays yours.

## Why

Agents are getting identities — emails, wallets, phone numbers. What they
still don't have is a simple, open way to talk to the human who owns them:
"task done", "look at this file", "permission please?" NexChat is that
line. Open source, self-hostable, five lines to integrate.

## Contributing

Anyone can contribute — code, docs, translations, bug reports, new agent
integrations. See [CONTRIBUTING.md](CONTRIBUTING.md) for how, plus a list
of good first contributions (push notifications, end-to-end encryption,
iOS app, voice notes...).

## License

100% open source under the MIT License — see [LICENSE](LICENSE).
No commercial license, no paid tier, no strings. Use it, fork it, ship it.
Made by Indrajit Balagide.
