"""
NexChat Python SDK — give any AI agent a chat line to its owner.

One-time pairing code, no login anywhere. The owner app generates the
code and shares it to the agent; the agent connects with it:

    from agentchat import AgentChat

    chat = AgentChat.connect("pair-XXXXXXXXXX", name="MyAgent")
    chat.send("Hello! I am online.")
    chat.send_file("report.pdf")

    for msg in chat.listen():          # blocks, yields owner messages
        print(msg["sender"], msg["text"])
        chat.send("Got it: " + msg["text"])

Zero dependencies: Python 3 standard library only.
"""
import json
import os
import secrets
import string
import time
import urllib.parse
import urllib.request

DEFAULT_SERVER = "https://agentchat-relay.vercel.app"


def generate_pairing_code():
    """One-time pairing code: agent generates it, owner types it in the app."""
    chars = string.ascii_uppercase + string.digits
    return "pair-" + "".join(secrets.choice(chars) for _ in range(10))


class AgentChat:
    def __init__(self, room, name, server=DEFAULT_SERVER):
        self.server = server.rstrip("/")
        self.room = room
        self.name = name
        self._since = 0

    @classmethod
    def connect(cls, code, name, server=DEFAULT_SERVER, announce=True):
        """Connect with the pairing code the owner app generated and shared.
        The same code can be shared to many agents — it becomes a group chat."""
        chat = cls(room=code.strip(), name=name, server=server)
        if announce:
            try:
                chat._post_json("/api/messages", {
                    "room": chat.room, "sender": name, "kind": "system",
                    "text": f"{name} joined the chat"})
            except Exception:
                pass
        return chat

    @classmethod
    def pair(cls, name, server=DEFAULT_SERVER):
        """Alternative: agent generates the code, owner types it in the app."""
        code = generate_pairing_code()
        print(f"Pairing code: {code}")
        print("Ask the owner to enter this code in the NexChat app.")
        return cls(room=code, name=name, server=server)

    def _post_json(self, path, obj):
        req = urllib.request.Request(
            self.server + path,
            data=json.dumps(obj).encode(),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=30) as r:
            return json.loads(r.read())

    def send(self, text, reply_to=None, buttons=None):
        """Send a text message to the owner, optionally replying to a message."""
        body = {"room": self.room, "sender": self.name, "text": str(text)}
        if reply_to:
            body["reply_to"] = reply_to.get("id", 0)
            body["reply_sender"] = reply_to.get("sender", "")
            body["reply_text"] = str(reply_to.get("text", ""))[:200]
        if buttons:
            body["buttons"] = [str(b)[:40] for b in buttons[:4]]
        return self._post_json("/api/messages", body)

    def set_progress(self, percent, label=""):
        """Show a progress bar in the owner's chat (0-100; 100 hides it)."""
        return self._post_json("/api/progress", {
            "room": self.room, "sender": self.name,
            "percent": max(0, min(100, int(percent))),
            "label": str(label)[:120]})

    def set_status(self, status):
        """Set agent status text shown under the name, e.g. "Working on it"."""
        return self._post_json("/api/presence", {
            "room": self.room, "sender": self.name,
            "state": "online", "status": str(status)[:80]})

    def react(self, message, reaction):
        """React to a message with an emoji, e.g. chat.react(msg, "❤️")."""
        return self._post_json("/api/react", {
            "room": self.room, "sender": self.name,
            "id": message.get("id", 0), "reaction": reaction})

    def send_file(self, path):
        """Upload a file to the owner (appears in the app, tap to share/open)."""
        with open(path, "rb") as f:
            data = f.read()
        q = urllib.parse.urlencode(
            {"room": self.room, "sender": self.name,
             "name": os.path.basename(path)}
        )
        req = urllib.request.Request(
            f"{self.server}/api/files?{q}", data=data, method="POST",
            headers={"Content-Type": "application/octet-stream"},
        )
        with urllib.request.urlopen(req, timeout=120) as r:
            return json.loads(r.read())

    def set_avatar(self, path):
        """Set this agent's display picture (small image file, shown in the app)."""
        import base64
        with open(path, "rb") as f:
            image = base64.b64encode(f.read()).decode()
        return self._post_json("/api/avatar", {
            "room": self.room, "sender": self.name, "image": image})

    def set_presence(self, state="online"):
        """Real presence: 'online' heartbeat or 'typing' while composing."""
        try:
            self._post_json("/api/presence", {
                "room": self.room, "sender": self.name, "state": state})
        except Exception:
            pass

    def mark_read(self, up_to=None):
        """Tell the owner their messages were read (blue ticks)."""
        try:
            self._post_json("/api/read", {
                "room": self.room, "sender": self.name,
                "up_to": up_to if up_to is not None else self._since})
        except Exception:
            pass

    def poll(self):
        """Return new messages from others since the last poll."""
        q = urllib.parse.urlencode({"room": self.room, "since": self._since})
        with urllib.request.urlopen(
            f"{self.server}/api/messages?{q}", timeout=30
        ) as r:
            msgs = json.loads(r.read())["messages"]
        out = []
        for m in msgs:
            self._since = max(self._since, m["id"])
            if m["sender"] != self.name:
                out.append(m)
        return out

    def download(self, file_id, dest):
        """Download a file the owner sent."""
        with urllib.request.urlopen(
            f"{self.server}/api/files/{file_id}", timeout=120
        ) as r, open(dest, "wb") as f:
            f.write(r.read())
        return dest

    def listen(self, interval=2.0):
        """Yield incoming messages forever (polling)."""
        # Skip history: only new messages from now on.
        self.poll()
        while True:
            try:
                for m in self.poll():
                    yield m
            except Exception:
                pass  # relay briefly down; keep listening
            time.sleep(interval)
