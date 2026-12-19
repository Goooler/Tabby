# AGENTS.md

Agents MUST read and strictly follow all rules defined in [`CONTRIBUTING.md`](CONTRIBUTING.md).

**Instructions for AI Agents:**

1. Make an atomic commit after completing each task. Do NOT use Conventional Commits.
2. Pass `--non-interactive` to Gradle commands to disable interactive console prompts.
3. Prefer using the `gh` CLI for GitHub-related tasks.
4. When updating Concord, check the JNI bridge and RPC client against the pinned header and schema. See `CONTRIBUTING.md` for artifact verification and runtime tests.
5. Keep legacy encrypted profile data intact. Never expose stored profile keys to the UI, logs or Binder clients.
