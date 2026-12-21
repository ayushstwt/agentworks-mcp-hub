# Contributing

## Build and test

You need JDK 21 and a running Docker. The tests start their own Postgres container and need no keys and no `.env`.

```powershell
.\mvnw.cmd clean verify
.\mvnw.cmd -f demo/mcp-server/pom.xml clean verify
```

On Linux and macOS use `sh ./mvnw` instead of `.\mvnw.cmd`. To run the hub from source, see
[Development](README.md#development).

## Changes

- Open an issue first if the change is large or alters how approvals, risk levels or secrets work.
- Add a test for new behaviour, and for every bug you fix.
- Never change a Flyway migration that is already on `main`. Add a new one.
- Put new settings into `McpHubProperties`, `application.yaml`, `.env.example`, `compose.full.yaml` and the README.
- Never repeat a tool call automatically. It may already have been executed.
- Do not log or store text from MCP servers, models or exceptions without redaction.

## Commits and pull requests

- Write the subject in the imperative, for example `Add retry for reading tools`, with at most 72 characters.
- Explain in the body why the change is needed, if the subject does not say it.
- Keep one topic per pull request. CI has to pass.

By contributing you agree that your contribution is licensed under the [Apache License 2.0](LICENSE).

Report vulnerabilities as described in [SECURITY.md](SECURITY.md), not in an issue.
