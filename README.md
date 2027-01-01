# BuildMedic

BuildMedic is a local Java CLI prototype for triaging failed GitHub Actions runs. It fetches run metadata and logs with the GitHub CLI, redacts common credential patterns, and gives a locally running Ollama model a bounded failure excerpt plus relevant Java files from the failed commit. It validates the model's unified diff and only applies/runs it in a temporary Git worktree when you explicitly pass `--run-tests`.

BuildMedic does **not** push, commit, create pull requests, execute model-generated shell commands, or modify your original checkout. Its optional PR-feedback mode posts a review comment only; a suggestion is not proof that a fix is correct.

## Requirements

- Java 21
- Git
- GitHub CLI (`gh`)
- Ollama and a local code model
- A local clone of the GitHub repository being analyzed

All software and the local model workflow can be used without a hosted LLM API. Ollama inference needs suitable local hardware.

## Install on Windows

Open PowerShell and install the tools with `winget`:

```powershell
winget install --id Microsoft.OpenJDK.21 --exact
winget install --id Git.Git --exact
winget install --id GitHub.cli --exact
winget install --id Ollama.Ollama --exact
```

Close and reopen PowerShell after installation so the updated `PATH` is loaded. Verify the tools:

```powershell
java -version
git --version
gh --version
ollama --version
```

The project includes Maven wrapper scripts, so you do not need to install Maven separately.

## Set up Ollama

If PowerShell says `ollama` is not recognized, install Ollama:

```powershell
winget install --id Ollama.Ollama --exact
```

Close **all** open PowerShell/Windows Terminal windows, open a new PowerShell window, and verify the CLI:

```powershell
ollama --version
```

If it is still not found, launch Ollama from the Windows Start menu (or sign out and back in to Windows), then open a fresh terminal. Do not run `ollama pull` until `ollama --version` works.

Pull the local coding model used in the examples:

```powershell
ollama pull qwen2.5-coder:7b
ollama list
```

Optionally check the model interactively:

```powershell
ollama run qwen2.5-coder:7b
```

Type a prompt and enter `/bye` to exit. The Ollama desktop app normally starts the local server automatically. If the CLI reports it cannot connect, start Ollama from the Start menu; in a separate terminal you can also run `ollama serve`. BuildMedic uses `http://localhost:11434` by default.

## Set up GitHub CLI

If PowerShell says `gh` is not recognized, install GitHub CLI first:

```powershell
winget install --id GitHub.cli --exact
```

Close **all** open PowerShell/Windows Terminal windows, open a new PowerShell window, and verify that the command is on `PATH`:

```powershell
gh --version
```

If it is installed but `gh` is still not found, add its install directory to your user `PATH`. The usual winget location is `C:\Program Files\GitHub CLI`:

```powershell
$ghDir = "$env:ProgramFiles\GitHub CLI"
$ghExe = Join-Path $ghDir "gh.exe"
if (-not (Test-Path $ghExe)) {
    winget list --id GitHub.cli --exact
    throw "gh.exe was not found at $ghExe. Check the winget output or reinstall GitHub CLI."
}

$userPath = [Environment]::GetEnvironmentVariable("Path", "User")
$pathEntries = @($userPath -split ";" | Where-Object { $_ })
if ($pathEntries -notcontains $ghDir) {
    [Environment]::SetEnvironmentVariable("Path", ((@($pathEntries) + $ghDir) -join ";"), "User")
}
$env:Path = "$ghDir;$env:Path"
gh --version
```

Once `gh --version` works, authenticate. If installation just completed, you can also close and reopen PowerShell to refresh `PATH`.

Authenticate to GitHub in a browser:

```powershell
gh auth login
```

Choose **GitHub.com**, **HTTPS**, and browser authentication when prompted. Verify login and access:

```powershell
gh auth status
gh run list --repo OWNER/REPOSITORY
```

For local triage, authenticate with read access to Actions and repository contents. The optional automated PR-feedback workflow uses its short-lived `GITHUB_TOKEN` with narrowly scoped comment permissions; it does not use a personal access token.

## Build and test

Windows PowerShell:

```powershell
.\mvnw.cmd --batch-mode clean verify
java -jar target/buildmedic-0.1.0.jar --help
java -jar target/buildmedic-0.1.0.jar triage --help
```

macOS/Linux:

```shell
./mvnw --batch-mode clean verify
java -jar target/buildmedic-0.1.0.jar --help
java -jar target/buildmedic-0.1.0.jar triage --help
```

The included Maven wrapper downloads Maven on first use, so a separate Maven installation is optional. Java 21 is still required.

The root CI workflow runs BuildMedic's tests and a small passing Maven fixture. It does not need Ollama credentials or GitHub write permissions.

BuildMedic sends only a bounded, sanitized failure excerpt and selected Java source to the local Ollama model. When a failing test is named in the stack trace, it also includes the matching production class when available so the model can compare test and implementation. BuildMedic rejects no-op, whitespace-only, and comment-only diffs and retries once with the rejection reason, diagnosis, and evidence. If the model still doesn't return a useful diff, the report keeps the diagnosis and says no patch was applied. Override the model or server URL with `--model` and `--ollama-url`.

## Publish this project as a public demo repository

Review the files first and confirm there are no personal logs, credentials, or other private files in the workspace. Then create a public repository and push the passing baseline:

```shell
git init
git add .
git commit -m "Initial BuildMedic prototype"
gh repo create buildmedic --public --source=. --remote=origin --push
```

GitHub Actions runs the CI workflow automatically after the push. You can also create the repository in the GitHub UI and add its URL as `origin` before pushing.

## Triage a failed run

From a local clone of the repository. By default, BuildMedic will show the validated proposal without executing it:

```powershell
java -jar path\to\buildmedic-0.1.0.jar triage `
  --repo OWNER/REPOSITORY `
  --run-id 123456789 `
  --repo-path . `
  --test-path examples/ci-fixture `
  --model qwen2.5-coder:7b
```

To explicitly apply the proposed patch and run the test:

```powershell
java -jar path\to\buildmedic-0.1.0.jar triage `
  --repo OWNER/REPOSITORY `
  --run-id 123456789 `
  --repo-path . `
  --test-path examples/ci-fixture `
  --model qwen2.5-coder:7b `
  --run-tests
```

`--test-path` is the Maven project directory to test inside the temporary worktree and is also the allowed patch scope. Omit it only when the failed repository root is the Maven project and root-level patches are intended. BuildMedic checks out the failed run's commit in a detached worktree, downloads that commit from `origin` if it is not already local, reads Java files named in the failure excerpt, then validates a Java-only diff. With `--run-tests`, it applies the diff in the temporary worktree and runs that project's Maven wrapper (or installed Maven) with `test`.

## Automate feedback on failed pull requests

The optional `.github/workflows/buildmedic-pr-triage.yml` workflow runs after a failed `BuildMedic CI` run for a **same-repository pull request only**. It checks out the target repository's trusted default branch separately from the BuildMedic source repository/ref configured in the workflow, fetches the failed run's logs and source, and asks the local Ollama model for a suggestion. It never checks out or executes PR code, runs proposed tests, applies a patch, pushes a commit, or deploys. A one-line replacement can be offered as a clickable GitHub **Apply suggestion** block only when its old line exactly matches a line added by the current PR. Other usable patches are shown as diff text; inline comments require a line match and an unchanged PR head, otherwise BuildMedic posts an overall PR comment. A JSON report is uploaded as a short-retention workflow artifact.

To enable it:

1. Add the workflow on the target repository's default branch. `workflow_run` uses the workflow definition on that branch, so it won't activate until the change is merged there. The failing workflow must be named `BuildMedic CI`, or update the `workflow_run.workflows` list to match.
2. Set `BUILDMEDIC_REPOSITORY` and `BUILDMEDIC_REF` in the workflow to the trusted BuildMedic source and ref. The workflow checks it out into `BUILDMEDIC_PATH`; it separately checks out the target repository into `TARGET_REPO_PATH`. For reproducible builds, use a release tag or commit SHA rather than a moving branch.
3. Set `TARGET_TEST_PATH` to the target repository's intended patch scope. The example value `examples/ci-fixture` is specific to this repository; use `.` only if Java changes anywhere in the target repository are acceptable.
4. Register a **Windows x64 self-hosted Actions runner** for the target repository, or make it available through an organization runner group, and give it the custom label `buildmedic`. Keep the runner online. GitHub's runner setup wizard provides the one-time registration token; do not save that token in the repository or a workflow file.
5. Install Java 21, Git, GitHub CLI, and Ollama where the runner account can access them. Install `qwen2.5-coder:7b` for that same account and ensure Ollama serves its API at `http://localhost:11434` while jobs run.
6. Allow the workflow's `GITHUB_TOKEN` permissions: `actions: read`, `contents: read`, `issues: write`, and `pull-requests: write`. These are declared in the workflow; do not add target-repository content write or deployment permissions. If the BuildMedic source repository is private, set the `BUILDMEDIC_CHECKOUT_TOKEN` secret to a read-only token for that repository.

The workflow ignores fork PRs and non-PR failures. The target repository is checked out at its default branch; BuildMedic reads the failed commit from that clone and fetches it from `origin` if needed. The self-hosted runner uses your machine's resources and local model, so treat PR logs and generated comments as untrusted input and keep the runner isolated from sensitive credentials.

To analyze a local log file instead of GitHub:

```powershell
java -jar target/buildmedic-0.1.0.jar triage `
  --log-file .\failure.log `
  --repo-path . `
  --test-path examples/ci-fixture
```

Reports are printed to the terminal. Add `--report json --output buildmedic-report.json` to save a JSON report. Exit codes: `0` tests passed (only possible with `--run-tests`), `1` no patch was proposed, tests were not run, or the proposed patch did not pass, `2` invalid arguments or an operational error.

## End-to-end demo: create a deliberate failing run

The `examples/ci-fixture` Maven project is normally green. Use a short-lived branch to commit a deterministic failing test so Actions has a real failed commit to analyze:

```powershell
git switch -c demo/intentional-test-failure
.\scripts\induce-demo-failure.ps1
git diff --check
git add examples/ci-fixture/src/test/java/dev/buildmedic/fixture/CalculatorTest.java
git commit -m "demo: introduce an intentional test failure"
git push -u origin demo/intentional-test-failure
```

Wait for the `BuildMedic CI` workflow to fail, then find its run ID:

```powershell
gh run list --repo OWNER/REPOSITORY --branch demo/intentional-test-failure
```

Run the triage command above with that run ID. The expected repair is the fixture's incorrect test expectation. Review the proposed diff first. If you want BuildMedic to test it, rerun the same command with `--run-tests`; it will test against the failed commit in a temporary worktree. Restore the demo branch afterward:

```powershell
.\scripts\reset-demo-failure.ps1
git add examples/ci-fixture/src/test/java/dev/buildmedic/fixture/CalculatorTest.java
git commit -m "demo: restore passing fixture"
git push
```

Do not merge the deliberately failing commit. Delete the demo branch when finished if you no longer need it.

## What is protected

- Local CLI access is read-only by default. `--post-pr-comment` is the explicit opt-in write path and is intended for the restricted workflow token.
- Log excerpts are sanitized and capped before being sent to the local model.
- Source context is limited to Java files named in the failure excerpt, then sanitized and capped.
- Patch paths must stay inside `--test-path`; only `.java` files are accepted. Path traversal, `.git`, GitHub workflow files, build files, `.env` files, keys, scripts, and binary patches are rejected.
- Maven tests are opt-in with `--run-tests`. Only a fixed Maven test command is run; model-generated commands are never executed.
- The proposed patch is applied only in a temporary detached worktree, which BuildMedic removes afterward.
- The report includes a concise test result and the proposed diff, not raw build logs.

## Prototype limitations

- Failure classification currently targets common Maven compile, test, dependency, and workflow errors.
- Secret redaction is pattern-based and cannot guarantee detection of every credential. Review what your logs contain before using the tool; do not send highly sensitive logs to any model.
- The model can produce an incorrect or unsafe Java change. Path checks and an isolated worktree reduce risk but do not sandbox code; Maven tests can execute project code with your user permissions. Review the diff before using `--run-tests`.
- Patch validation is intentionally conservative: only Java files inside the selected test scope are allowed. Dependency/build-file and workflow fixes can be diagnosed but are not patched by this prototype.
- Maven test execution may require dependency downloads and can fail for unrelated network or environment reasons.
- This is a local prototype; there is no hosted service, automatic PR creation, automatic commit, patch application, or deployment. Automated feedback requires your own registered self-hosted runner and local Ollama server.

## Troubleshooting

| Problem | Try |
|---|---|
| `gh` not found or authentication error | Install GitHub CLI, run `gh auth login`, then `gh auth status`. |
| Run cannot be read | Confirm the owner/repository and run ID; check Actions read permission and log retention. |
| Failed commit cannot be fetched | Ensure `origin` points to the repository and your credential can read its contents. |
| Cannot connect to Ollama | Start Ollama and verify `ollama list`; pass the correct `--ollama-url` if using another port. |
| Model is missing | Run `ollama pull qwen2.5-coder:7b`, or pass a model already installed locally. |
| Patch is rejected | Check the report's reason. The patch must be a unified diff and only change files under `--test-path`. |
| Patch tests fail | Inspect the diff and Maven failure output locally; BuildMedic does not claim an unverified fix. |
