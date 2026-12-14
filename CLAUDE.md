# Privacy rules

Privacy matters in this repository. Follow these rules for every change:

- Never put private email addresses, Claude session links, passwords, tokens, keys, local file paths, usernames, or internal hostnames/IPs into code, docs, commits, commit messages, or pull request descriptions.
- Never use a private email address as commit author. Use a GitHub noreply address.
- Do not add a `Claude-Session` trailer or a claude.ai session URL to commits or pull requests.
- Before every commit and push, check the staged diff and the commit message for the items above. If anything is found, stop and report it instead of committing.
- Keep user-specific and generated files out of git, for example `xcuserdata/`, `run/`, `logs/`, `local.properties`, and `.env`.
