# Security Policy

## Reporting a Vulnerability

Do not report a suspected vulnerability through a public issue.

Use GitHub's private vulnerability reporting at:

<https://github.com/kartickbiswas/NX-Code/security/advisories/new>

Please report vulnerabilities privately to the repository maintainers with:

- Affected component and version
- Reproduction steps
- Impact assessment
- Relevant logs or a proof of concept
- Suggested remediation, where available

The maintainer team will acknowledge the report, assess severity and impact, coordinate a fix, and determine an appropriate disclosure date.

## Handling Secrets

Do not commit:

- API keys intended to be private
- Signing keys or keystores
- OAuth client secrets
- Access tokens
- Personal local paths
- Firebase service credentials
- Environment files containing secrets

Use Android credential storage and environment-specific configuration for sensitive values.

## Android Configuration

The repository may include Firebase client configuration for a specific app package. Firebase API keys in `google-services.json` identify the application configuration; they do not replace server-side authorization. Restrict and monitor cloud resources independently.
