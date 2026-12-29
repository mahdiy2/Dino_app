"""Inject a local, non-production push into a booted simulator."""
import argparse
import json
import subprocess
import uuid

parser = argparse.ArgumentParser()
parser.add_argument("account", help="Currently signed-in simulator username")
parser.add_argument("kind", choices=("private", "group", "activity", "announcement"))
parser.add_argument("--sender", default="taskandroid")
parser.add_argument("--group", type=int, default=1)
parser.add_argument("--device", default="booted")
parser.add_argument("--title", default="DinoSocial simulator test")
parser.add_argument("--print-only", action="store_true")
args = parser.parse_args()
target = dict(account=args.account, kind=args.kind, eventId=str(uuid.uuid4()))
if args.kind in ("private", "group"):
    target["sender"] = args.sender
if args.kind == "group":
    target["groupId"] = args.group
payload = json.dumps(dict(aps=dict(alert=dict(title=args.title, body="Tap to check the destination.")),
                          destination=target))
if args.print_only:
    print(payload)
else:
    subprocess.run(["xcrun", "simctl", "push", args.device, "com.sec.message.ios", "-"],
                   input=payload, text=True, check=True)
