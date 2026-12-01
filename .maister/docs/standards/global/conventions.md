## Development Conventions

### Documentation Changes With the Code
A change updates, in the same pull request, the documents it makes wrong: `README.md`, `DESIGN.md`, `GLOSSARY.md`, the ADRs and these standards. Read an area's ADR before writing to it; a departure amends it, and review checks it. An ADR written ahead of the code is rechecked when the code lands (the course's slides quote the ADRs).

### Branches Follow BRANCHES.md
`BRANCHES.md` names the target branch and how a change reaches the lesson branches.

### Conventional Commit Titles
A PR title is a Conventional Commit (main is built from squash merges titled by the PR): `<type>(<scope>)!: <description>`.
- Types: `feat` `fix` `docs` `style` `refactor` `perf` `test` `build` `ci` `chore` `revert`
- Scope optional, free-form, lowercase kebab-case (`auth`, `platform`, `frontend`, `deps`)
- `!` marks a breaking change
- Description in English, states the outcome, no trailing period
- Branch commits stay free-form (squashed away)

Example: `fix(auth): a disabled account gets the same 401 as a wrong password`

### Configuration and Secrets
Per-environment configuration comes from environment variables read in `application.yml`; secrets stay out of git.

### Minimal Dependencies
Add a dependency only when the platform (Spring Boot, Chakra UI, the JDK) cannot do the job.
