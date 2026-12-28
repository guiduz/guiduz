# Installazione e prova

## Installare l'APK

1. Copia l'APK sul telefono e aprilo. Android chiede di consentire l'installazione da quella fonte.
2. Apri SeniorCare e segui i sei passi. Servono circa cinque minuti.
3. Se Android blocca SMS o "Mostra sopra altre app": Impostazioni → App → SeniorCare → menu ⋮ →
   "Consenti impostazioni con limitazioni", poi riprova.
4. Su Samsung, Xiaomi, Oppo e Huawei togli l'app dai risparmi energetici del produttore:
   è la causa più comune di avvisi che smettono di arrivare.

## Prove da fare prima di affidarlo a qualcuno

Serve un secondo telefono, inserito come familiare. Segna l'esito: diverse di queste cose
dipendono dal produttore e nessun test automatico può confermarle.

| Prova | Risultato atteso |
|---|---|
| Silenzioso attivo, chiama il familiare | Suona forte dal primo squillo; dopo, torna silenzioso o in vibrazione |
| Non disturbare attivo, chiama il familiare | Suona (familiare nei preferiti, chiamate dai preferiti consentite) |
| Rispondi mentre suona | La suoneria smette subito |
| Chiama uno sconosciuto | Rispetta la scelta fatta nelle impostazioni |
| SOS per 3 secondi | Parte la chiamata in vivavoce; arrivano SMS e posizione |
| SOS con due SIM | Parte senza chiedere quale SIM usare |
| Impostazioni → Invia SMS di prova | L'SMS arriva e il diario lo conferma |
| Impostazioni → Prova gli avvisi, a telefono bloccato e non | Lo schermo si accende, si sente la voce |
| Batteria sotto il 15% e poi il 10% | Avviso giallo, poi rosso e SMS |
| Riavvia il telefono, sbloccalo, non aprire l'app, chiama il familiare | Suona forte |
| Lascia il telefono fermo una notte | Al mattino la notifica "SeniorCare è attivo" c'è ancora |

## Firma personale

Senza `keystore.properties` la build release usa la chiave di debug: va bene per provare, ma
un APK firmato con un'altra chiave non può aggiornarlo (bisogna disinstallare e riconfigurare).
Prima di installarlo sul telefono definitivo crea la tua chiave e conservane una copia:

```
keytool -genkeypair -v -keystore seniorcare.jks -alias seniorcare -keyalg RSA -keysize 4096 -validity 10000
```

e un file `keystore.properties` nella cartella del progetto (già escluso da git):

```
storeFile=seniorcare.jks
storePassword=...
keyAlias=seniorcare
keyPassword=...
```

## Distribuzione

- **Google Play**: sconsigliata per ora. Le regole vietano il monitoraggio di adulti anche
  consenzienti, e il controllo inattività ci ricade facilmente; `SEND_SMS` richiede inoltre
  un'autorizzazione speciale.
- **APK diretto**: da gennaio 2027 Google estende gradualmente nel mondo la verifica degli
  sviluppatori. L'account a distribuzione limitata è gratuito e copre fino a 50 dispositivi.
