# OpenEdit Lab development routine

For every version-planning request, read [the release guide](docs/releases.md), [the roadmap](ROADMAP.md) and [the changelog](CHANGELOG.md) first. Use the version plan template in .github/ISSUE_TEMPLATE/version_plan.md locally if GitHub is unavailable.

- Propose a version, a user outcome, a short list of changes with acceptance checks, exclusions and device coverage. Keep proposals separate from completed work.
- For user-visible changes, add a plain-language Unreleased entry, update affected guides and include regression coverage. Document exceptions in the handoff.
- Preserve project compatibility, familiar control positions and preview/export agreement. Check responsiveness on constrained hardware when available. Report device gaps explicitly.
- At release time, follow docs/releases.md. Include verified new features, fixes, known issues, upgrade instructions, checksums and an announcement draft. A fix-only patch is fine.
- Report actual command results. Never commit signing credentials or private media. Creating a remote, pushing, publishing a release and announcing it externally require explicit authorization.
