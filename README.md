<div align="center">

<img src="docs/media/logo.png" alt="Vexia Zovex" width="96" />

# VEXIA ZOVEX
### `ANDROID AI COMPANION · DELUXE EDITION`

**The autonomous AI agent that lives inside your Android device — speak or type one command, and it executes tasks silently in the background.**

Operates any Android app on a hidden virtual screen, browses the web, runs Python/Node/Linux sandboxes, generates images and videos, handles live voice calls, and automates phone workflows — all while you keep using your screen uninterrupted.

<br/>

**[ ⬇️ Download Latest APK ](../../releases/latest)** &nbsp;·&nbsp; **[ 📦 Source Code ](../../tree/main)** &nbsp;·&nbsp; **[ ⚙️ GitHub Actions ](../../actions)**

`Android 10–16` &nbsp;•&nbsp; `Zero Root` &nbsp;•&nbsp; `Local-First Privacy` &nbsp;•&nbsp; `Apache-2.0 License`

</div>

---

## ⚡ Core System Pillars

| Pillar | Architecture & Advantage |
| :--- | :--- |
| 📱 **Zero-Interruption Virtual Display** | Launches and controls third-party apps on an isolated background screen with independent focus — keep scrolling, gaming, or chatting on your main display without interruption. |
| 🧩 **Universal App & Web Control** | Reads live UI accessibility trees and visual screen context like a human operator. Works with any app or website out of the box with zero per-app API hooks required. |
| 📲 **Zero-Root & Self-Configuring** | Single APK installation. Pairs once over built-in Wireless Debugging (`0.1ms` local shell bridge) with no root access and no tethered PC required. |
| 🔒 **Local-First Vault & Privacy** | No middleman cloud server. Your memories, execution logs, and encrypted credentials stay strictly on your phone, talking directly to your chosen model endpoints. |
| 🧠 **Self-Improving Skill Engine** | Remembers your preferences automatically and converts completed multi-step demonstrations into reusable `SKILL.md` workflows. |

---

## 🛠️ Capabilities Matrix

### 📱 Autonomous App & Screen Control
* **Floating Capsule Overlay:** Trigger **Ask About This Screen** from inside any app to analyze context, draft replies, or extract items in real time.
* **System Assistant Integration:** Bind **Vexia Zovex** to your power button / digital assistant gesture to capture your active screen and launch multi-step tasks hands-free.
* **Smart Human Hand-Off:** Automatically pauses and hands control back to you whenever sensitive screens appear (passwords, 2FA verification codes, or payment checkouts).

### 🌐 Desktop-Class Built-In Browser
* **Persistent Sessions:** Stays signed in across websites, handles file downloads/uploads, inspects DOM structure, clicks elements, and compiles multi-source research tables automatically.

### 🧮 Per-Chat ARM64 Linux Sandbox
* **Full Code Execution:** Every conversation includes an isolated Linux sandbox running **Python, Node.js, and Shell** to chart expenses, merge screenshots into Excel/PDFs, transcribe audio, and process files locally.

### 🎨 Multimodal Creation & Real-Time Voice Calls
* **Image & Video Generation:** Generate and edit images or short videos directly in chat using connected providers (OpenAI, Gemini, Seedance, and custom endpoints).
* **Live AI Voice & Call Handling:** Supports interruptible **Gemini Live / OpenAI Realtime** voice conversations, offline voice packs, and automated call answering/placing with post-call action summaries.

### ⏰ Scheduled Automation & Custom Mini-Apps
* **Background Cron Tasks:** Schedule recurring routines (e.g., daily GitHub issue triage, price-drop alerts, or app check-ins) that run even while your screen is locked.
* **Instant Mini-Apps:** Ask Vexia Zovex to build dedicated micro-tools right inside chat (such as habit trackers or expense ledgers) with persistent local storage.

---

## 🔗 Remote Control & MCP Bridge

Control your phone from anywhere or let desktop AI coding agents dispatch tasks directly to **Vexia Zovex**:

| Entry Point | How It Works |
| :--- | :--- |
| **Floating Capsule** | Tap the edge capsule inside any app to inspect the current screen, speak a command, or monitor background virtual-display progress in a live mini-preview. |
| **Desktop AI Agents (MCP)** | Connect **Claude Code, Cursor, Codex, or Manus** over USB, Wi-Fi, or **Tailscale** using per-client isolated MCP tokens. |
| **Messaging Channels** | Send one-line commands remotely via **Telegram, Discord, Slack, or Feishu** and receive screenshots and results right back in chat. |

---

## 🚀 Quick Start (3 Steps)

1. **Install APK:** Download the latest build from **[Releases](../../releases/latest)** (Android 10+ required; Android 14–16 recommended for full background virtual display focus).
2. **Connect a Model:** Open **Settings → Model** and add an API key, local server endpoint (**Ollama / LM Studio**), or sign in directly with a **ChatGPT, xAI/Grok, or OpenRouter** account.
3. **Enable Phone Control:** Open **Settings → Set up phone control** and complete the one-time Wireless Debugging pairing wizard to unlock background app automation.

> **First Command to Try:** *"Set alarms for 9:40 and 10:00 tomorrow morning, then check the top trending Kotlin repos on GitHub."*

---

## 📱 Device Compatibility

| Subsystem | Minimum Requirement | Recommended |
| :--- | :--- | :--- |
| **Chat, Web & Files** | Android 10 (API 29) | Android 14+ |
| **Background Virtual Display** | Android 12 (API 31) | Android 14 – 16 (Independent display focus) |
| **Linux Sandbox** | `arm64-v8a` CPU | 8 GB+ RAM |

*(Tip: Run **Settings → Phone control → Compatibility self-check** inside the app to verify virtual display focus, battery unrestricted state, and touch injection on your device.)*

---

## 🏗️ System Architecture

```text
┌───────────────────────────┐
│  Voice / Text / Capsule   │
└─────────────┬─────────────┘
              ▼
┌───────────────────────────┐      ┌─────────────────────────────────────┐
│     VEXIA ZOVEX CORE      │◄────►│   LLM & Multimodal Model Providers  │
│     (On-Device Agent)     │      │    (Direct Encrypted Connection)    │
└─────────────┬─────────────┘      └─────────────────────────────────────┘
              │
              ├──► Background Virtual Display ──► Any Android App
              ├──► Built-In Desktop Browser   ──► Websites & Research
              ├──► ARM64 Linux Sandbox        ──► Python · Node · Shell
              └──► Comms & Remote Bridge      ──► Live Calls · MCP · Chat Bots
