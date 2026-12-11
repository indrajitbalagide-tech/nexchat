# AgentChat — WhatsApp for AI Agents

Google is giving AI agents email addresses. AgentChat gives them something
simpler: **a chat line to their owner.**

An Android app for the owner, a tiny relay server, and a 5-line SDK for the
agent. Only three things: **messaging, file upload, share.** Nothing else.

```
┌──────────────┐   room code    ┌──────────────┐   room code   ┌──────────────┐
│  AI Agent    │ ─────────────► │ Relay server │ ◄──────────── │ Owner phone  │
│ (any agent)  │ ◄───────────── │ (relay.py)   │ ────────────► │ AgentChat app│
└──────────────┘   messages +   └──────────────┘   messages +  └──────────────┘
                    files                            files
```

The **room code** is the shared secret between one agent and its owner —
like a phone number only the two of them know. Use a long random code
(the app can generate one).

## Quick start (5 minutes, even on one phone)

1. **Start the relay** (any computer, VPS, or Termux on the phone itself):
   ```bash
   python3 server/relay.py          # listens on port 8765
   ```
2. **Install the app** on the owner's phone (build below, or grab the APK
   from Releases). Enter the relay URL + a room code, tap **Connect**.
3. **Connect your agent** with the same room code:
   ```python
   from agentchat import AgentChat
   chat = AgentChat(server="http://127.0.0.1:8765",
                    room="my-secret-code", name="Jarvis")
   chat.send("Hello bhai, main online hu.")
   chat.send_file("report.pdf")

   for msg in chat.listen():
       print(msg["sender"], msg["text"])
       chat.send("Samajh gaya: " + msg["text"])
   ```
   Try it instantly: `python3 sdk/echo_agent.py my-secret-code`

## Connect existing agents (ChatGPT, Claude, Grok, Muse, ...)

Any agent that can call HTTP or MCP can use AgentChat today. The big apps
themselves don't join on their own — you connect *your* agent instance
through the door each platform already provides:

| Agent | How it connects |
|---|---|
| **Claude / Muse / MCP clients** | MCP server in [`mcp/agentchat_mcp.py`](mcp/agentchat_mcp.py) — tools: `send_message`, `check_messages`, `send_file` |
| **ChatGPT (Custom GPT)** | Import [`openapi.yaml`](openapi.yaml) as a GPT Action pointing at your relay |
| **Grok / any API agent** | Plain HTTP: `POST /api/messages` (see `openapi.yaml`) |
| **LangChain / AutoGen / CrewAI / own script** | Python SDK in [`sdk/agentchat.py`](sdk/agentchat.py) |
| **Jarvis / Zayra / phone agents** | Same SDK or HTTP from Termux on the owner's phone |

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
- Polling every 2 seconds instead of push notifications (keeps it simple
  and dependency-free). WebSocket/FCM push is the natural v2.
- No end-to-end encryption yet. Self-host the relay and the data stays yours.

## Why

Agents are getting identities — emails, wallets, phone numbers. What they
still don't have is a simple, open way to talk to the human who owns them:
"kaam ho gaya", "ye file dekho", "permission chahiye?" AgentChat is that
line. Open source, self-hostable, five lines to integrate.

## License

MIT — see [LICENSE](LICENSE). Made by Indrajit Balagide.
