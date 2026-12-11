#!/usr/bin/env python3
"""
AgentChat MCP server — lets MCP-capable agents (Claude, Muse, and other
MCP clients) message their owner through AgentChat.

Zero dependencies: JSON-RPC over stdio, Python standard library only.

Configure in your MCP client, e.g.:

  {
    "mcpServers": {
      "agentchat": {
        "command": "python3",
        "args": ["/path/to/agentchat_mcp.py"],
        "env": {
          "AGENTCHAT_SERVER": "http://127.0.0.1:8765",
          "AGENTCHAT_ROOM": "my-secret-code",
          "AGENTCHAT_NAME": "Claude"
        }
      }
    }
  }

Tools: send_message, check_messages, send_file.
"""
import json
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "sdk"))
from agentchat import AgentChat  # noqa: E402

chat = AgentChat(
    server=os.environ.get("AGENTCHAT_SERVER", "http://127.0.0.1:8765"),
    room=os.environ.get("AGENTCHAT_ROOM", "demo-room-123"),
    name=os.environ.get("AGENTCHAT_NAME", "Agent"),
)

TOOLS = [
    {
        "name": "send_message",
        "description": "Send a text message to your owner on AgentChat.",
        "inputSchema": {
            "type": "object",
            "properties": {"text": {"type": "string"}},
            "required": ["text"],
        },
    },
    {
        "name": "check_messages",
        "description": "Check for new messages/files from your owner on AgentChat.",
        "inputSchema": {"type": "object", "properties": {}},
    },
    {
        "name": "send_file",
        "description": "Send a file to your owner on AgentChat (owner can download and share it).",
        "inputSchema": {
            "type": "object",
            "properties": {"path": {"type": "string"}},
            "required": ["path"],
        },
    },
]


def call_tool(name, args):
    if name == "send_message":
        chat.send(args["text"])
        return "Message sent to owner."
    if name == "check_messages":
        msgs = chat.poll()
        if not msgs:
            return "No new messages."
        lines = []
        for m in msgs:
            if m["kind"] == "file":
                lines.append(
                    f"{m['sender']} sent file {m['file_name']} "
                    f"({m['file_size']} bytes, file_id={m['file_id']})"
                )
            else:
                lines.append(f"{m['sender']}: {m['text']}")
        return "\n".join(lines)
    if name == "send_file":
        chat.send_file(args["path"])
        return f"File sent: {args['path']}"
    return f"Unknown tool: {name}"


def reply(id_, result):
    sys.stdout.write(json.dumps({"jsonrpc": "2.0", "id": id_, "result": result}) + "\n")
    sys.stdout.flush()


def main():
    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            req = json.loads(line)
        except Exception:
            continue
        method = req.get("method", "")
        id_ = req.get("id")
        if method == "initialize":
            reply(id_, {
                "protocolVersion": "2024-11-05",
                "capabilities": {"tools": {}},
                "serverInfo": {"name": "agentchat", "version": "1.0.0"},
            })
        elif method == "tools/list":
            reply(id_, {"tools": TOOLS})
        elif method == "tools/call":
            params = req.get("params", {})
            try:
                text = call_tool(params.get("name", ""), params.get("arguments", {}))
                reply(id_, {"content": [{"type": "text", "text": text}]})
            except Exception as e:
                reply(id_, {
                    "content": [{"type": "text", "text": f"Error: {e}"}],
                    "isError": True,
                })
        elif id_ is not None:
            reply(id_, {})


if __name__ == "__main__":
    main()
