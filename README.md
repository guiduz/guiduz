# SeniorCare

App Android per il telefono di una persona anziana. La configura una volta un familiare;
da lì in poi avvisa quando la batteria è scarica, fa suonare sempre le chiamate dei
familiari e offre una schermata semplice con contatti grandi e tasto SOS.

Non è un launcher e non ha bisogno di un server: gli avvisi ai familiari partono via SMS.

- [Installazione e prova su un telefono](docs/INSTALLAZIONE.md)
- [Design, limiti e decisioni](docs/DESIGN.md)

```
export ANDROID_HOME=/percorso/android-sdk
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleRelease
```

Richiede JDK 21 e Android SDK 36. L'app funziona da Android 10 in su.

SeniorCare non è un dispositivo di emergenza certificato: senza rete, credito o batteria
l'SOS non parte. Per i soccorsi si chiama il 112.
