# Contributing to Editsle

Contributions of all kinds are welcome — from bug reports and hardware compatibility tests to translations and code improvements.

## Ways to Help

1. **Test Smart Card Readers**: Open a [Tested Reader Report](https://github.com/Lotverp/editsle/issues/new?template=reader_compatibility.yml) with your reader model, OS/Android version, and card chip so we can expand the hardware compatibility table.
2. **Add or Improve Translations**: Localization files live in [`i18n/`](i18n/) (`en.json`, `es.json`, `fr.json`, `ge.json`, `it.json`, `pt.json`, `tr.json`). All translation files must share the exact same key set (verified automatically by `I18nCatalogJvmTest`).
3. **Code & Bug Fixes**: Fork the repository, create a feature/fix branch from `main`, and open a Pull Request.

## Local Verification

Before submitting a Pull Request, run the full check suite:

```bash
./gradlew check
```

To run the desktop app or build the Android debug APK locally:

```bash
./gradlew :desktopApp:run
./gradlew :androidApp:installStandardDebug
```

## License

By contributing to Editsle, you agree that your contributions will be licensed under the [GNU General Public License v3.0](LICENSE).
