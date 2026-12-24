---
name: feishu
display: Feishu messages
description: Read, reply and send messages in Feishu - to groups or individuals; also covers handling direct messages forwarded by the computer-side connector
aliases: ["Feishu", "Lark", "lark"]
apps: ["feishu"]
sites: ["feishu.cn"]
terms: ["feishu", "group", "direct message", "mention", "read receipt", "cloud doc", "connector"]
---

## When to use

Use this skill when the user wants to read messages in Feishu (Lark), find a group, reply, or send a passage to a group or person. When the user only says "send a message" but names Feishu, use this too; when another app is named, use that app's skill.

## Entry points

- The Feishu app on the phone opens with the existing phone-operation tools, like operating any other app.
- A direct message forwarded by the computer-side Feishu connector arrives as an ordinary task; handle it by the task body, and the connector is responsible for sending the final reply back to Feishu.

## Steps

1. **Find the conversation**: locate the target by group name, remark name or recent message; when many groups and people share a name, open the profile and check avatar, members or email before tapping - do not tap the wrong one.
2. **Read**: open the conversation and read the body, scrolling up when needed; note the sender, time, whether you were @-mentioned, and any attachments or cloud-doc links. Unread state follows the red dot in the list.
3. **Draft**: write it out clearly per the user's intent. If they only want the draft, give only the draft; if they said to send it, send once written without asking again.
4. **Send**: get into the right conversation and type the body; in group chats use Feishu's @ picker when someone must be mentioned, never hand-type a string that looks like a name.
5. **Check**: after sending, find the message bubble in the conversation and confirm there is no red exclamation mark or "send failed". For group messages also glance at whether it went to the right group.

## Feishu-specific gotchas

- Group and one-on-one input boxes behave differently: in group chats the @, topic replies and quote replies sit above the input box - confirm whether you are "replying to a message" or "sending a new message" before sending.
- "Read" only means the other side saw it, not that they replied; never treat read status as proof of completion.
- Cloud-doc links open a different interface entirely; when reading document content do not treat it as chat body.
- A recalled message leaves a notice; the preview from before the recall is not a message that still exists.

## Direct messages forwarded by the computer-side connector

- These tasks carry their body from the Feishu connector on the computer. Handle the content per the user's request and write the final reply clearly; the connector sends it back to Feishu.
- Without an explicit receipt, do not claim "already sent to Feishu"; saying "the reply is written, the connector will send it" is right.
- Never put webhooks, tokens or App Secrets in replies, logs or tool arguments.

## What counts as done (evidence to verify)

Read: key points and times come from the conversation body after opening it. Send: the sent message is visible in the conversation, with the right recipient/group and content. Connector-forwarded tasks: the reply is complete and no send result was fabricated.

## When to stop and hand back to the user

Stop and hand back when a login, QR scan or verification code is needed, or when same-named objects/recipients have more than one candidate and the user must choose.
