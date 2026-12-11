#!/usr/bin/env python3
"""Demo agent: echoes owner messages back. Shows the whole loop in 15 lines.

Usage:
  1. python3 ../server/relay.py
  2. python3 echo_agent.py [room-code]
  3. Open the AgentChat app, same server + room code, send a message.
"""
import sys
from agentchat import AgentChat

room = sys.argv[1] if len(sys.argv) > 1 else "demo-room-123"
chat = AgentChat(server="http://127.0.0.1:8765", room=room, name="EchoAgent")
chat.send("Hello! I am EchoAgent. Send me anything and I will echo it back.")
print(f"EchoAgent listening in room '{room}' ... Ctrl+C to stop")
for msg in chat.listen():
    if msg["kind"] == "file":
        print("File mila:", msg["file_name"], msg["file_size"], "bytes")
        chat.download(msg["file_id"], "received_" + msg["file_name"])
        chat.send(f"File received: {msg['file_name']} ({msg['file_size']} bytes)")
    else:
        print(msg["sender"], "->", msg["text"])
        chat.send("Echo: " + msg["text"])
