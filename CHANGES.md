# Changelog — eduwisp-android-dpc

## Non rilasciato / Unreleased

- Ponte dell'app Studente: la segnalazione porta anche chi riguarda (`about`: chi segnala o dei compagni). / *Reports carry who they concern.*

## 0.10.0 — 2026-12-28

- SOS a scuola (ADR-0045, proposta): metodi `sos` e `sos_cancel` del canale dell'app Studente. Al momento dell'SOS il DPC ascolta i beacon iBeacon per 4 secondi (permessi Bluetooth e posizione concessi da proprietario del dispositivo, mai ascolto in background) e manda subito l'SOS; senza beacon parte senza zona.

- Segnalazioni (ADR-0043): il canale dell'app Studente ha i metodi `report_teachers` e `report`. La segnalazione parte subito e non viene mai salvata sul tablet; senza rete l'app lo dice allo studente.

## 0.9.1 — 24 dicembre 2026

- Indirizzo della demo aggiornato: `demo.eduwisp.org` non esiste più, ora `demo-school.eduwisp.org` (scuola) e `demo-family.eduwisp.org` (famiglia). / *Demo address updated: `demo.eduwisp.org` no longer exists.*
- Strumenti di build aggiornati: Gradle 9.9.4, Android Gradle Plugin 9.5.3 (Kotlin integrato), Kotlin 2.4.21 (la più recente supportata da CodeQL), Compose BOM 2026.12.00, compileSdk 37.1 (targetSdk invariato). / *Build tools updated: Gradle 9.9.4, AGP 9.5.3 with built-in Kotlin, Kotlin 2.4.21, Compose BOM 2026.12.00, compileSdk 37.1; targetSdk unchanged.*

- 0.9.0 — A schermo acceso il tablet controlla le novità ogni 30 secondi: lo sblocco del docente arriva subito. Dopo il QR si apre da sola «Di chi è questo tablet?»: matricola o nome e cognome, più la data di nascita. Sui tablet con SIM le app di sistema per telefonare non si sospendono mai (numeri di emergenza). Account bloccati (`accounts_config_disabled`): lo studente non può aggiungere né togliere account. / *0.9.0 — Account changes can be disabled.*
- 0.8.1 — L'app dello studente riceve di nuovo gli avvisi quando cambia qualcosa: nella versione di rilascio R8 toglieva il riferimento al listener. / *0.8.1 — The student app is notified of changes again: R8 had stripped the listener reference in release builds.*
- 0.8.0 — Il DPC si aggiorna da solo: il server lo propone nella policy come app della piattaforma e il DPC si reinstalla in silenzio con lo stesso meccanismo delle app obbligatorie (solo versioni più recenti, stessa firma), per ultimo nel ciclo; il DPC e l'app dello studente non compaiono nell'elenco delle app dello studente. / *0.8.0 — The DPC updates itself.*
- 0.7.0 — Aggiornamento delle app obbligatorie (ADR-0020): se l'APK sul server è diverso da quello installato, il DPC lo scarica, lo verifica e lo installa solo se la versione è più recente; l'impronta dell'APK installato si calcola una volta per versione, e un APK scartato (non più recente o rifiutato da Android) non si riscarica finché non cambia. L'attesa tra due tentativi vale solo per lo stesso APK. Provato sull'emulatore con l'app studente 0.1.0 → 0.1.1 dalla demo. / *0.7.0 — Required apps are updated to newer server APKs.*
- 0.6.0 — Canale per l'app dello studente (ADR-0023): `StudentBridgeProvider` protetto da un permesso di firma, con vista delle app consentite e sospese, esito delle richieste con la motivazione del docente, scelta del maggiorenne; l'app dello studente firmata dal progetto non viene mai sospesa; nuovi campi facoltativi delle richieste nella policy. / *0.6.0 — Signature-protected local bridge for the student app.*
- 0.5.0 — Richieste di app (ADR-0021): elenco «App bloccate dalla scuola» con «Chiedi alla scuola» e motivazione facoltativa; invio anche senza rete appena possibile; stato della richiesta (in attesa, respinta) aggiornato dalla policy; le app vietate compaiono senza pulsante. / *0.5.0 — App requests from the tablet.*
- 0.4.0 — App obbligatorie (ADR-0020): se la scuola ha caricato l'APK, il tablet lo scarica dal proprio server con la sua credenziale, ne verifica impronta SHA-256 e nome del pacchetto e lo installa in silenzio, già al primo ciclo dopo la registrazione; loghi delle app sui pulsanti «Installa». / *0.4.0 — Silent install of required apps from school-hosted APKs; app logos.*
- 0.3.0 — App (ADR-0019): elenco di app consentite (le altre app con icona sono sospese, con il messaggio della scuola), app vietate dalla piattaforma sempre bloccate, sblocchi temporanei richiusi alla scadenza anche senza rete, app obbligatorie segnalate allo studente con il link allo store, installazioni da fonti sconosciute vietate, VPN e DNS privato non configurabili. Le app di sistema essenziali e la schermata Home non vengono mai sospese. Provato sull'emulatore Android 15 con il server demo. / *0.3.0 — App allowlist, forbidden apps, timed unlocks enforced offline, required apps, VPN and private DNS locked.*
- 0.2.0 — Studenti maggiorenni (ADR-0018): se la scuola lo chiede, la schermata mostra la scelta sull'accesso dei familiari; la scelta si conferma con il blocco schermo (senza blocco schermo non si può scegliere), resta in attesa se il server non è raggiungibile e si invia con il rapporto di stato. / *0.2.0 — Adult students choose on the device, confirmed with the screen lock, whether family members keep access.*
- Prototipo v0 in Kotlin (minSdk 29, targetSdk 36): device owner con provisioning QR (`GET_PROVISIONING_MODE`, `ADMIN_POLICY_COMPLIANCE`), registrazione, lettura della policy e rapporto di stato con il protocollo v0. / *Kotlin prototype v0: device owner with QR provisioning, enrollment, policy and status with protocol v0.*
- Impostazioni `camera_disabled` e `screen_capture_disabled`; quelle sconosciute o non applicabili vengono segnalate al server. / *Settings `camera_disabled`, `screen_capture_disabled`; unknown or failed ones are reported.*
- Sincronizzazione periodica con WorkManager, un ciclo alla volta; funziona offline con l'ultima policy applicata. / *Periodic sync with WorkManager, one cycle at a time; offline-safe.*
- Credenziale del dispositivo cifrata con l'Android Keystore; backup disattivato; solo HTTPS. / *Device credential encrypted with Android Keystore; backups disabled; HTTPS only.*
- Interfaccia in italiano (predefinita) e inglese con l'avviso di dispositivo gestito e l'attribuzione «Basato su EduWISP». / *Italian (default) and English UI with managed-device notice and attribution.*
- Test sulla JVM con gli esempi ufficiali del protocollo; CI con build, test, lint e controllo di allineamento degli esempi. / *JVM tests on official protocol examples; CI with build, tests, lint and example sync check.*
- Creazione del repository (fase di progettazione). / *Repository created (design phase).*
- Licenza AGPL-3.0-or-later con termini aggiuntivi (sezione 7), publiccode.yml e controllo DCO. / *AGPL-3.0-or-later licence with additional terms, publiccode.yml and DCO check.*
