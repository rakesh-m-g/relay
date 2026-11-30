## What changed

<!-- A short description of the change and why it's needed. -->

## How it was tested

<!-- Devices, OS versions, and what you tried. Screenshots for UI changes. -->

## Checklist

- [ ] `./gradlew test :app:assembleRelease` passes
- [ ] `shared/` has no `java.*`, `android.*` or `org.json` imports (if touched)
- [ ] Windows still compiles (`./gradlew :desktop:compileKotlin`) (if `shared/` was touched)
- [ ] [FEATURES.md](../FEATURES.md) updated for new or changed features
- [ ] No secrets, keys or personal data added
