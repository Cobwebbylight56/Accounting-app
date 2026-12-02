# Specialist agents for Finance Tracker

The agents in `.claude/agents/` are loaded by Claude Code when a session starts in this repository, and can hand
a piece of work to one of them. Each is a specialist that knows this app.

| Agent | Use it to |
|---|---|
| `code-reviewer` | Review a change for bugs, data loss and missing tests before it's pushed |
| `android-accessibility-auditor` | Check screens work with TalkBack, large text and for people with poor sight or shaky hands |
| `privacy-engineer` | Check where the household's financial data goes — Claude API, backups, alerts, exports — and that nothing leaks |
| `household-walkthrough` | Walk through a screen as someone in the household who isn't technical, and say what confuses them |
| `reality-checker` | Check a "done" claim against real evidence: tests, the CI build, design screenshots |
| `android-app-builder` | Build or change Compose screens, Room data and Hilt wiring the way this project does |

Adapted from The Agency (MIT); see `THIRD_PARTY_NOTICES.md` beside this file.
