# SeniorCare

App Android (Kotlin, Compose) per anziani. Leggere `docs/DESIGN.md` prima di cambiare comportamento.

- Build: `ANDROID_HOME=/opt/android-sdk ./gradlew :app:assembleDebug`
- Test: `./gradlew :app:testDebugUnitTest` (JVM + Robolectric); lint: `./gradlew :app:lintDebug`
- Prova su emulatore: `python3 e2e/prova.py <apk release>`; in CI gira a ogni push su Android 11, 14 e 15.
- Testi all'utente in italiano, in `res/values/strings_*.xml`: frasi brevi, dare del tu, niente gergo.
- La logica (soglie, orari, decisioni) sta in classi Kotlin pure con test; i componenti Android restano sottili.
- Schermate dell'anziano: tasti di almeno 72dp, testo di almeno 20sp, mai solo colore o solo icona.
- Mai mettere un permesso negato nella condizione di far crashare l'app: degradare e registrare nel diario.
