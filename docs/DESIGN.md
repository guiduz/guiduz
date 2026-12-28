# SeniorCare: design dell'MVP

App Android normale (non launcher, non dialer, non app SMS) installata sul telefono
dell'anziano e configurata una volta dal familiare. Nessun server: gli avvisi al
familiare partono via SMS.

## Cosa fa

| Funzione | Come |
|---|---|
| Batteria scarica | Schermo intero, voce e suono al 15% (di notte solo al 10%); SMS ai familiari al 10% |
| Il familiare suona sempre | `CallScreeningService` riconosce il numero e alza la suoneria prima dello squillo; a fine chiamata ripristina |
| Promemoria suoneria spenta | Avviso in Home e a schermo; ripristino automatico opzionale |
| Modalità aereo | Avviso in Home e a schermo, con pulsante che apre il pannello di sistema (Android vieta di riaccenderli da soli) |
| Internet assente | Avviso solo in Home |
| Numeri sconosciuti | Suona / silenzia / rifiuta, a scelta (default: suona) |
| SOS | Pressione di 3 s: chiamata in vivavoce al primo familiare e SMS a tutti i familiari; la posizione segue in un secondo SMS. Senza familiari apre il 112 |
| Controllo inattività | Spento di default. "Tutto bene?" a schermo tre volte in 15 minuti; senza risposta, SMS |
| Home semplice | Orologio, data, batteria a parole, contatti con foto, torcia, WhatsApp, fotocamera, foto |
| Voce | Una parola: "Maria", "torcia", "foto", "aiuto" |

## Decisioni e motivi

- **Niente ruolo dialer.** Il ruolo di filtro chiamate basta a leggere il numero in
  arrivo senza permessi sul registro chiamate. Con `READ_CONTACTS` passano di lì anche i
  numeri in rubrica. Va data risposta entro 5 s: tetto interno di 1,5 s, risposta sempre in `finally`.
- **Non disturbare.** Da Android 15 un'app non può spegnerlo, e Telecom lo valuta in
  parallelo al filtro. Il rimedio principale è di configurazione: i familiari tra i
  preferiti e "chiamate dai preferiti" consentite. Riserva: l'app suona da sé con
  `USAGE_ALARM` finché il telefono squilla, al massimo 60 s; serve `READ_PHONE_STATE` per
  sapere quando smettere. Da Android 15 l'app non tocca mai il filtro: creerebbe una regola sua.
  Uscire dal silenzioso lo spegnerebbe senza poterlo riaccendere: l'app lo fa solo se neanche le
  sveglie passano (silenzio totale), perché lì sarebbe l'unico modo di far sentire il familiare.
  Dopo la chiamata "silenzioso" torna come vibrazione, perché chiederlo accenderebbe Non disturbare.
- **112.** Un'app non dialer può solo aprire il tastierino già compilato. L'SOS chiama il
  familiare; non è un dispositivo di emergenza certificato e l'app lo dice.
- **Blocco sconosciuti.** Sospeso per 60 minuti dopo un SOS o una chiamata al 112, così i soccorsi possono richiamare.
- **SMS in coda.** Se la rete rifiuta un SMS si riprova dopo 1, 5 e poi ogni 15 minuti, fino a 2 ore
  per l'SOS e 1 ora per gli altri. Tetto di 6 al giorno solo per quelli della batteria.
- **Avvisi e telefonate.** Durante una chiamata partono gli SMS ma non gli avvisi a schermo.
- **Riavvio.** Non vale come "sto bene": una domanda senza risposta si ripete da capo.
- **targetSdk 36.** Non passare a 37 senza rivedere l'audio in background (Android 17).
- **Distribuzione diretta (APK).** Google Play vieta il monitoraggio di adulti anche
  consenzienti; il controllo inattività ricade facilmente lì. Una versione Play dovrebbe
  escluderlo. Per i sideload: account sviluppatore "distribuzione limitata" (50 dispositivi).
- **Trasparenza.** Notifica persistente, testo degli SMS visibile in configurazione, diario
  di ciò che l'app ha fatto. La posizione parte solo con l'SOS premuto e solo verso i familiari.

## Escluso dall'MVP

Kiosk/anti-disinstallazione (richiede Device Owner), Return to Base e WhatsApp mediato
(richiedono Accessibilità), risposta automatica in vivavoce (il vivavoce non è affidabile
senza ruolo dialer), dashboard remota e tutor AI (richiedono un server).

## Moduli

- `core`: impostazioni, diario, confronto numeri, contratti `PhoneMonitor` e `PhoneActions`
- `guard`: servizio in background, chiamate, SMS, SOS, inattività
- `home`: schermata dell'anziano, avvisi a schermo intero, voce
- `setup`: configurazione guidata, impostazioni con PIN, permessi, diario
- `ui`: tema e componenti condivisi
