# Coding and Git standards

## Coding and files

- Use Russian for conversation and documentation unless the user or project instructions say otherwise; an existing document keeps its current language.
- Follow the existing stack and conventions. Inspect relevant implementation before adding a competing abstraction.
- Write text files as UTF-8 without BOM, including scripts and configs. Keep `.ps1` files ASCII-only so Windows PowerShell 5.1 needs no BOM. In Windows PowerShell 5.1 (no `&&`, `||`, or `??`), `-Encoding UTF8` adds a BOM: write with PowerShell 7 or `[IO.File]::WriteAllText(path, text, [Text.UTF8Encoding]::new($false))`. Preserve existing line endings; remove a BOM when it breaks a tool or the file is in scope. Avoid converting unrelated files.
- Preserve unrelated user changes. Keep credentials and secret values out of output, logs, and commits.
- Never weaken, skip, or delete failing tests or working behavior to make checks pass; prefer a minimal, complete diff without speculative wrappers or unrelated refactors.

## Git

- Follow the repository's commit convention; otherwise use Conventional Commits with a meaningful optional scope.
- Use a working branch. Follow the user's branch choice; when none is given, use `<agent>/<short-description>` (`codex/...` in Codex, `claude/...` in Claude Code).
- Stage only files belonging to the requested change, preserving existing staged work.
- Commit only when included in the request or previously authorized. Group an approved plan into the fewest logical commits; one logical change is one commit, not one commit per step.
- Push and create PRs only after explicit user approval for that push; a push can trigger production rebuilds or deployments. Approval of a commit does not cover the push.
- Deliver functional commits (`feat`, `fix`, `refactor`, `perf`) to `main` only through a pull request from a working branch. Never commit or push them directly to `main`.
- Merge a PR only after explicit user approval for that merge and after its CI checks pass; use the repository's usual merge method, keep the branch unless the user asks to delete it, then update the local default branch.
- After a functional commit, propose the next step: push the branch and open a PR into `main`, naming the branch, the target, and what the push may trigger.
- A commit is delivered only when a PR containing it is open or merged. Before pushing to a branch whose PR is already merged or closed, propose a new branch from current `main` and a new PR.
- After pushing, finish agreed verification and corrections.

## Execution and Authorization Protocol (Human-in-the-Loop)

- Planning or discussion mode, or an explicit ban on execution: do NOT run mutating commands on the host (disks, VMs, files, software installation).
- Automated approvals (stop hooks, auto mode, tool allowlists) do NOT replace explicit confirmation from the user in chat.
- For new mutating work, announce the whole plan once: its steps, exact commands or edits, and the expected outcome. Wait for explicit approval ("Делай", "Согласовано", "Proceed").
- An approved plan authorizes all of its steps. Run them in order, verify each, handle small surprises inside the plan, and report once at the end. Do not ask between steps and do not commit per step.
- Stop and ask only when the scope of the plan has to change, a failure needs a decision, or a step is outward-facing or hard to reverse and the plan did not name it: push, PR, merge, deleting user files or remote data, remote or production systems, spending money, handling secrets.
- Approval covers the approved plan, not later work or other places.
