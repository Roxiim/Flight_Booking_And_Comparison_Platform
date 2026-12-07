# Flight_Booking_And_Comparison_Platform

## Autentificare locală

Aplicația folosește access token-uri JWT Bearer semnate cu HS256, valabile 30 de minute. Înainte de pornire setează variabila de mediu `JWT_SECRET_BASE64` cu o cheie aleatoare de cel puțin 32 de bytes, codificată Base64. De exemplu, în PowerShell:

```powershell
$bytes = New-Object byte[] 32
$rng = [Security.Cryptography.RandomNumberGenerator]::Create()
$rng.GetBytes($bytes)
$env:JWT_SECRET_BASE64 = [Convert]::ToBase64String($bytes)
$rng.Dispose()
```

În IntelliJ, adaugă `JWT_SECRET_BASE64` la **Run Configuration → Environment variables**. Nu pune cheia în `application.properties` sau Git. Testele au o cheie izolată, exclusiv pentru H2.

Endpoint-uri:

- `POST /api/v1/auth/register` — creează doar un cont `CUSTOMER` și returnează token.
- `POST /api/v1/auth/login` — autentifică prin email/parolă și returnează token.
- Pentru endpoint-uri protejate trimite `Authorization: Bearer <accessToken>`.

Conturile existente rămân compatibile: parola folosește formatul PBKDF2-HMAC-SHA256 existent, cu 310.000 de iterații și salt individual. Rolele `CUSTOMER`, `AIRLINE_ADMIN` și `PLATFORM_ADMIN` sunt emise ca autorități în token. Rutele publice includ căutarea zborurilor și cataloagele; operațiile de administrare și booking cer autentificare și rolul corespunzător. Customer-ul poate accesa numai propriile rezervări, iar airline admin este verificat față de `airline_id` la administrarea aeronavelor, etapelor, tarifelor și serviciilor zborului.

### Acces public și API-ul airline admin (audit 03)
- **Public (fără cont):**
  - `GET /api/v1/flights/**`, inclusiv `GET /flights/{id}/fares` și harta de locuri per zbor `GET /flights/{id}/segments/{segmentId}/seats`;
  - `GET /api/v1/flight-fares/{id}`: tariful unui zbor, aceleași date ca `/flights/{id}/fares`;
  - cataloagele `GET /airports`, `/airlines`, `/services`, `/addons`.
- **Flota (D15):** `GET /api/v1/aircraft/**` (listă, detaliu, `/aircraft/{id}/seats`, `/aircraft/by-airline/{id}`) este doar pentru `AIRLINE_ADMIN` (numai flota proprie) și `PLATFORM_ADMIN`.
- **Scrieri generice (DA-7):** `POST/PUT/DELETE` pe `/flights/**`, `/aircraft/**`, `/flight-fares/**` și `/aircraft-seats/**` sunt doar pentru `PLATFORM_ADMIN`.
- **Airline admin-ul scrie numai prin `/api/v1/airline-admin/**`:**
  - zboruri: `POST/PUT/DELETE /flights`, `POST /flights/{id}/cancel`;
  - `POST /flights/{id}/status`, cu `{"status":"DELAYED"|"SCHEDULED"}`;
  - `PUT /flights/{id}/fare`, cu `{"price", "changesAllowed", "refundAllowed"}`, doar EUR;
  - `PUT/DELETE /flights/{id}/services/{serviceId}`;
  - `POST/PUT/DELETE /flights/{id}/addon-prices`;
  - aeronave și locuri: `/aircraft/**`; `DELETE /aircraft/{id}` șterge o aeronavă fără zboruri sau programe, împreună cu locurile ei;
  - servicii proprii: `/services`; ștergerea detașează serviciul de pe zboruri; `POST /services/{id}/flights/upcoming` și `DELETE /services/{id}/flights` îl atașează/detașează în bloc (`{affectedFlights}`).
- **Liste airline admin (audit 03, A-08):**
  - `GET /airline-admin/flights`: paginat (`page`, `size` 1–100, implicit 20); `departure` = `UPCOMING` (implicit), `PAST` sau `ALL`; `sortBy` = `departureTime` sau `flightNumber`; `direction`; filtre `search`, `origin`, `destination`, `date`, `status`. Valorile invalide → 422. Răspuns `{flights: Page, bookedFlightIds}`;
  - `GET /airline-admin/flights/options`: listă ușoară pentru dropdown-uri (`search`, `departure`, `aircraftId`, `limit` ≤ 100), cu `operatedByAirline` pe segmente;
  - `GET /airline-admin/flights/{id}/addon-prices`, `GET /airline-admin/flights/{id}/services`, `GET /airline-admin/pricing/summary`.
- **Servicii pe zbor:** `GET /api/v1/flights/{id}/services` (public) întoarce doar serviciile atașate efectiv zborului, aceleași ca `services` din detaliul zborului. Toate vederile clientului (`/flights/search`, `GET /flights/{id}`, `GET /flights/{id}/services`) arată aceeași listă: doar serviciile atașate (pe fiecare etapă, cele partajate și cele ale companiei care o operează), fără serviciile descriptive cu același nume ca un add-on plătit sau „Seat selection” (acelea se vând ca add-on cu preț). Ecranele airline admin (`/airline-admin/flights/{id}/services`, detaliul de admin) arată toate serviciile atașate. Ecranul airline admin compune lista completă din `GET /airline-admin/services` (partajate + proprii) și `GET /airline-admin/flights/{id}/services` (atașate).
- **Orare recurente (audit 03, M-3, V12):** `/api/v1/airline-admin/schedules`, compania vine din token:
  - `GET` (paginat: `active`, `search`, `page`, `size` ≤ 100), cu `upcomingFlights` și `bookedFlights` per orar; `GET /{id}` cu următoarele 10 date;
  - `POST` creează și generează; `PUT /{id}` cere `version` (altfel 409); `POST /{id}/deactivate`, `POST /{id}/activate`; nu există DELETE;
  - `POST /preview` cu `{scheduleId?, action: SAVE|ACTIVATE|DEACTIVATE, schedule?}` întoarce impactul `{created, updated, removed, kept, unchanged, nextDates}`, calculat cu aceleași reguli, fără să scrie nimic;
  - validări: aeronave proprii cu locuri configurate; conexiunea e operată de compania proprie; aeroporturi diferite; etapă 20 min–20 h; escală 30–1440 min; WEEKLY cu cel puțin o zi; INTERVAL 1–30 zile; start ≥ azi (la creare sau când se schimbă); sfârșit obligatoriu, ≥ start, cel mult un an; doar EUR; variație 0–50%; număr de zbor unic între orarele active cu perioade suprapuse;
  - ruta și numerele de zbor nu se mai schimbă după creare (dezactivare + orar nou);
  - sincronizare: zborurile viitoare fără rezervări (în afară de cele expirate), needitate manual și SCHEDULED se actualizează pe loc la schimbarea orei, aeronavei sau prețului; datele scoase din recurență se șterg (sau se anulează, dacă le referă o rezervare expirată), datele noi se generează; zborurile cu rezervări, cele editate manual (`schedule_detached`) și cele trecute nu se ating;
  - rândul orarului e blocat (`SELECT … FOR UPDATE`) atât de modificare, cât și de generatorul zilnic, care citește datele existente din bază după blocare.
- **Ore (V11):** orele de plecare și sosire sunt locale aeroportului. Aplicația validează ordinea pe instante reale și completează `departure_time_utc`/`arrival_time_utc` la fiecare creare sau editare; baza verifică ordinea pe coloanele UTC ale segmentelor.
- **Validări (A-15):**
  - numărul de zbor e normalizat la majuscule și are formatul `[A-Z0-9]{2,3}[0-9]{1,4}[A-Z]?`;
  - un segment durează cel mult 20 h;
  - o companie nu poate folosi același număr pentru alt segment în aceeași zi locală. Același segment fizic din mai multe itinerarii e permis;
  - prețurile au cel mult 2 zecimale; o aeronavă are cel mult 853 de locuri.
- **Itinerarii mixte (DA-6):**
  - proprietarul itinerariului le gestionează (preț, anulare), dar segmentele operate de altă companie se trimit neschimbate;
  - compania care operează un segment poate citi zborul, harta de locuri a propriului segment și manifestul propriilor pasageri.

Token-urile sunt stateless; nu există refresh token sau revocare înainte de expirare în această fază. Folosește HTTPS în afara dezvoltării locale.

## Căutare și comparare zboruri

`GET /api/v1/flights/search` (și aliasul existent `GET /api/v1/flights`) caută itinerarii complete, inclusiv itinerarii cu conexiuni. Parametrii principali:

| Parametru | Tip / valori | Detalii |
|---|---|---|
| `origin`, `destination` | coduri IATA, 3 litere | Obligatorii și diferite. |
| `departureDate` | `YYYY-MM-DD` | Obligatoriu; nu poate fi în trecut. |
| `returnDate` | `YYYY-MM-DD` | Opțional; returnează separat pagina zborurilor de întoarcere. |
| `passengers` | 1–9 | Implicit `1`; rezultatele cer locuri libere pentru toți pasagerii. |
| `cabinClass` | `ECONOMY`, `PREMIUM_ECONOMY`, `BUSINESS`, `FIRST` | Opțional; trebuie să existe locuri în clasa cerută pe fiecare segment. Tariful nu definește clasă în schema curentă. |
| `minPrice`, `maxPrice` | decimal | Filtrează prețul per pasager al opțiunilor tarifare. |
| `minDurationMinutes`, `maxDurationMinutes` | număr întreg | Durata totală de la primul segment la ultimul, inclusiv escalele. |
| `numberOfStops` | întreg ≥ 0 | Număr exact de opriri; alternativ `stops=DIRECT`, `ONE_STOP` sau `TWO_OR_MORE`. |
| `airlineId` | ID | Itinerariul trebuie să conțină cel puțin un segment operat de compania aleasă. |
| `departureTimeRange`, `arrivalTimeRange` | `NIGHT`, `MORNING`, `AFTERNOON`, `EVENING` | Ferestre locale: noapte 00:00–06:00, dimineață 06:00–12:00, după-amiază 12:00–18:00, seară 18:00–24:00. |
| `maxLayoverMinutes` | număr întreg ≥ 0 | Limita maximă a fiecărei escale. Segmentele trebuie oricum să aibă conexiuni între 30 minute și 24 ore. |
| `baggageIncluded` | `true` / `false` | `true` cere bagaj de cabină sau bagaj de cală conform tarifului; bagajul personal este returnat separat. |
| `sortBy` | `CHEAPEST`, `MOST_EXPENSIVE`, `SHORTEST_DURATION`, `EARLIEST_DEPARTURE`, `EARLIEST_ARRIVAL`, `FEWEST_STOPS` | Implicit `EARLIEST_DEPARTURE`; egalitățile au departajare stabilă. |
| `page`, `size` | întregi | Implicit `0`, respectiv `20`; `size` maxim 100. |

Exemplu: `GET /api/v1/flights?origin=OTP&destination=CDG&departureDate=2027-02-10&passengers=2&cabinClass=ECONOMY&sortBy=CHEAPEST&page=0&size=20`.

Răspunsul are `outbound` și, dacă este cerut, `returnFlights`, fiecare cu `content`, `page`, `size`, `totalElements`, `totalPages`, `first` și `last`. Fiecare itinerariu conține segmente ordonate, escale, locuri disponibile pe clasă, tarifele reale și totalul fiecărui tarif pentru numărul cerut de pasageri. `facets` și `recommendations` sunt calculate pentru rezultatele de plecare după validarea disponibilității. Recomandarea best-value folosește scorul ponderat `50% preț normalizat + 30% durată normalizată + 20% opriri normalizate`; scorul mai mic este preferat.

- `GET /api/v1/flights/{id}?passengers=2&cabinClass=ECONOMY` returnează itinerariul detaliat numai dacă este complet și are locuri și tarife bookable.
- `GET /api/v1/flights/compare?ids=12,13,14&passengers=2` compară 2–4 itinerarii și returnează același set de informații tarifare și operaționale.

Schema nu conține URL pentru logo de companie sau cabin class la nivel de tarif; de aceea `airlineLogoUrl` și `fare.cabinClass` sunt `null`. Prețurile sunt comparate numeric în moneda salvată de tarif; conversia valutară nu este implementată.

## Rezervare, locuri și plată simulată

`POST /api/v1/bookings` creează atomic o rezervare `PENDING`, snapshot-uri de tarif și add-on și blochează locurile timp de 15 minute. Identitatea clientului este preluată din JWT; nu se trimite `userId` în corp. Se trimit până la nouă pasageri și unul sau două itinerarii (dus și întors). **Locurile sunt opționale** (check-in, faza 1): `segments` poate fi gol sau poate lista doar unele segmente, iar un pasager primește cel mult un loc pe segment (indexurile pasagerilor încep de la zero). Un pasager fără loc primește gratuit un loc standard la check-in-ul online. Exemplu de structură:

```json
{
  "passengers": [{
    "firstName": "Ana",
    "lastName": "Popescu",
    "dateOfBirth": "1998-04-12",
    "passportNumber": "",
    "nationality": "RO"
  }],
  "itineraries": [{
    "flightId": 21,
    "fareId": 55,
    "segments": [{
      "segmentId": 80,
      "seats": [{ "passengerIndex": 0, "aircraftSeatId": 901 }]
    }],
    "addons": [{ "addonId": 4, "passengerIndex": 0, "quantity": 1 }]
  }]
}
```

Pentru a afișa harta, folosește `GET /api/v1/flights/{flightId}/segments/{segmentId}/seats`; răspunsul indică `available` pentru fiecare loc și nu include date despre pasagerii care l-au ocupat. Adaugă sau schimbă selecția existentă prin `/api/v1/booking-flights/{bookingFlightId}/segments/{segmentId}/seats`; prețul trimis de client nu este folosit.

**Prețul locurilor (V13, D-CI-2):**
- fiecare loc costă `aircraft.standard_seat_price` + `aircraft_seats.additional_price` (suprataxa); harta întoarce `price`, `surcharge` și `priorityPrice`, plus `additionalPrice` pentru compatibilitate;
- un pasager cu Priority Boarding (add-on-ul cu codul `PRIORITY_BOARDING`) pe aceeași direcție plătește doar suprataxa, deci un loc STANDARD îi este gratuit; adăugarea sau scoaterea Priority pe o rezervare PENDING recalculează prețul locurilor acelui pasager;
- prețul standard se setează per aeronavă de airline admin (`standardSeatPrice` în `/airline-admin/aircraft`, implicit 8.00); locurile deja rezervate își păstrează prețul.

**Capacitatea (faza 1):** fiecare pasager al unei rezervări active (CONFIRMED sau PENDING neexpirată) ocupă un loc pe fiecare segment al itinerariului, în cabina locului ales sau, fără loc, în cabina direcției (`booking_flights.cabin_class`, implicit ECONOMY). Căutarea, crearea rezervării, adăugarea unui pasager și schimbarea locului verifică această capacitate sub lock-ul pe zbor; o cabină plină dă 422 („The economy cabin is full…”), chiar dacă harta arată locuri fizic libere.

**Date personale (D-CI-9):** `passportNumber` apare mascat în toate răspunsurile (`•••• 4567`); dacă clientul trimite înapoi valoarea mascată la `PUT /bookings/{id}/passengers/{pid}`, numărul salvat nu se schimbă. Numărul documentului nu apare în manifest sau în CSV.

**Manifestul airline admin** (`/airline-admin/manifest` și `/export`) are câte un rând per pasager și segment propriu, inclusiv pasagerii fără loc (`seatNumber: null`, „Unassigned” în CSV).

**Catalog (platform admin):** un add-on cu `code` (de exemplu `PRIORITY_BOARDING`) e add-on de sistem: răspunsul are `system: true`, se poate edita, dar nu se poate șterge (422), iar codul nu se poate seta sau schimba prin API. Aeroporturile cer `countryCode` ISO-3166 alpha-2 valid (400 dacă lipsește sau nu are două litere, 422 dacă nu e un cod ISO). Add-on-urile globale cumpărabile și prețurile lor reale sunt expuse prin `/api/v1/addons`; serviciile asociate zborurilor (`flight_services`) nu au preț și tabel de snapshot în rezervare, deci sunt informații incluse, nu elemente taxabile.

Inițiază plata simulată cu `POST /api/v1/bookings/{bookingId}/payments` și `{ "paymentMethod": "CARD" }` sau metoda simulată acceptată de enum. Procesează rezultatul folosind `POST /api/v1/payments/{paymentId}/simulate` și `{ "successful": true }`. Plata nu mai cere locuri pe toate segmentele. Succesul confirmă rezervarea și răspunsul include PNR; eșecul marchează plata `FAILED`, rezervarea `CANCELLED` și eliberează locurile. O rezervare pending neplătită expiră după 15 minute. Istoricul clientului este `GET /api/v1/bookings`, detaliile sunt `GET /api/v1/bookings/{id}`, iar anularea eligibilă este `POST /api/v1/bookings/{id}/cancel`.

Schema curentă nu conține gen sau date de contact distincte pentru pasager. Boarding pass-urile se emit la check-in-ul online (mai jos).

## Check-in online (faza 2, V14)

Designul complet și jurnalul: `docs/features/checkin-design.md`. Necesită migrarea `database/V14__online_checkin.sql`. Toate endpoint-urile cer JWT de client (titularul rezervării); platform admin poate doar citi starea și boarding pass-urile. Erorile au codul în paranteze la începutul mesajului (`[CHECKIN_NOT_OPEN] …`): 409 pentru conflicte de stare, 422 pentru reguli.

| Pas | Endpoint |
|---|---|
| Starea per direcție (fereastră, motiv, sesiune) | `GET /api/v1/bookings/{id}/checkin` |
| Pornire / reluare (201 nouă, 200 existentă) | `POST /api/v1/bookings/{id}/checkins` cu `{ "bookingFlightId": … }` |
| Sesiunea (pasageri, documente, segmente, oferte, coș) / abandon | `GET` / `DELETE /api/v1/checkins/{id}` |
| Confirmarea pasagerului (+ document doar la internațional) | `PUT /api/v1/checkins/{id}/passengers/{pid}` cu `{ "confirmed": true, "document": { "type": "PASSPORT", "number", "nationality", "issuingCountry", "expiryDate" } }` |
| Harta de locuri (preț, `priorityPrice`, disponibilitate) | `GET /api/v1/checkins/{id}/segments/{sid}/seats` |
| Coșul (înlocuit integral; locurile sunt ținute 10 min) / golire | `PUT` / `DELETE /api/v1/checkins/{id}/cart` cu `{ "seats": [{ "passengerId", "segmentId", "aircraftSeatId" }], "addons": [{ "passengerId", "addonId", "quantity" }] }` |
| Plata simulată (idempotentă după `idempotencyKey`) | `POST /api/v1/checkins/{id}/payment` cu `{ "orderId", "paymentMethod": "CARD", "successful": true, "idempotencyKey" }` |
| Finalizare (declarații obligatorii) | `POST /api/v1/checkins/{id}/complete` cu `{ "dangerousGoodsDeclared": true, "termsAccepted": true, "noRefundAcknowledged": true }` |
| Boarding pass-uri (QR PNG, `VOID` fără QR; pentru platform admin fără câmpul QR) | `GET /api/v1/checkins/{id}/boarding-passes` |

**Reguli principale:**
- fereastra se deschide cu 24 h înainte de prima plecare a direcției (cu 30 de zile dacă **toți** pasagerii au Priority Boarding) și se închide cu 60 min înainte; rezervarea trebuie să fie CONFIRMED, iar zborul să nu fie anulat;
- documentul (PASSPORT sau NATIONAL_ID) se cere doar dacă un segment al direcției e internațional (sau un aeroport n-are cod de țară); NATIONAL_ID doar când toate capetele sunt în UE/SEE/CH (`checkin.national-id-countries`); documentul trebuie să fie valabil până la ultima sosire a direcției;
- prețurile din coș sunt calculate de server: loc = preț standard + suprataxă, cu Priority (deținut sau din același coș) doar suprataxa; un loc cumpărat la rezervare nu se schimbă; un coș de 0 € se aplică fără plată;
- la finalizare, pasagerii fără loc primesc gratuit locuri STANDARD alăturate în cabina direcției (fără STANDARD libere: cel mai ieftin loc special, gratuit); boarding pass-urile au grupul 1 (Priority) sau 2, număr de ordine unic pe segment, ora de îmbarcare cu 40 min înainte de plecare și poarta `flight_segments.gate` sau una simulată;
- QR-ul conține un payload semnat HMAC-SHA256 (cheie derivată din `JWT_SECRET_BASE64`), fără document sau dată de naștere;
- după check-in, rezervarea nu se mai poate anula cu rambursare (`cancellationBlockedReason: "CHECKED_IN"`, 409 `[CHECKED_IN]`); un check-in neterminat nu blochează nimic și se abandonează la anulare;
- **D7:** dacă zborul e anulat de companie, se rambursează și plățile de check-in, sesiunile devin `VOID`, iar boarding pass-urile `VOID` (fără QR);
- job-ul de expirare (`booking.expiration.check-interval-ms`) eliberează locurile ținute expirate, coșurile expirate și sesiunile expirate.

**Airline admin și platform admin (faza 4):**
- manifestul (`/airline-admin/manifest` și `/export`) are `checkedIn`, `boardingGroup`, `boardingSequence` și locul; filtrul `checkedIn=true|false`; CSV-ul are coloanele `Checked in`, `Group`, `Seq.`, `Seat`, fără date de document;
- poarta: `PUT /api/v1/airline-admin/flights/{flightId}/segments/{segmentId}/gate` cu `{ "gate": "B12" }` (litere mari și cifre, maximum 8; `null` o șterge), doar pe segmentele proprii (altfel 403/404); boarding pass-urile, și cele deja emise, arată poarta nouă;
- platform admin citește `GET /bookings/{id}/checkin` și boarding pass-urile, fără QR și fără date de document; nu poate modifica nimic.

Configurarea este în `application.properties` (`checkin.*`); valorile implicite sunt cele de mai sus. Rezervările demo `DEMO-CHECKIN-1…4` din `database/demo_checkin.sql` acoperă cazurile principale (vezi `database/README.md`).

## Monitorizare

Configurarea e în `src/main/resources/monitoring.properties`, importat de `application.properties` (și de cel din teste).

**Actuator** (`spring-boot-starter-actuator`, `micrometer-registry-prometheus`):

| Endpoint | Acces |
|---|---|
| `GET /actuator/health` (și `/health/liveness`, `/health/readiness`) | public; arată starea componentelor (`db`, `diskSpace`, `ping`); detaliile (de exemplu tipul bazei de date) doar pentru `PLATFORM_ADMIN` |
| `GET /actuator/info` | public (`app.name`, `app.description` și `build.*`: versiune, artefact, momentul build-ului, din goal-ul `build-info` al `spring-boot-maven-plugin`) |
| `GET /actuator/metrics`, `/actuator/metrics/{name}` | doar `PLATFORM_ADMIN` (401 fără token, 403 pentru `CUSTOMER` și `AIRLINE_ADMIN`) |
| `GET /actuator/prometheus` | doar `PLATFORM_ADMIN` |
| orice alt `/actuator/**` (env, beans, loggers, heapdump etc.) | închis pentru toți (nu e expus; `SecurityConfig` îl refuză oricum) |

Un scraper Prometheus trimite `Authorization: Bearer <token de platform admin>`. Tokenul expiră după 30 de minute, deci pentru un scraper permanent e mai simplu un **port de management separat**, neexpus în afară:

```powershell
$env:MANAGEMENT_SERVER_PORT = "8081"
$env:MANAGEMENT_SERVER_ADDRESS = "127.0.0.1"
```

Pe portul separat se aplică aceleași reguli de acces, dar portul ascultă doar local.

**Pagina „System status" (platform admin):** `GET /api/v1/platform-admin/system-status`, doar `PLATFORM_ADMIN` (401 fără token, 403 pentru `CUSTOMER` și `AIRLINE_ADMIN`). `SystemStatusService` adună datele din Actuator/Micrometer într-un singur DTO, ca frontendul să nu apeleze `/actuator/**`:

```json
{
  "status": "UP", "database": "UP", "measuredAt": "2026-12-07T10:00:00Z", "uptimeSeconds": 7500,
  "memory": { "usedBytes": 268435456, "maxBytes": 1073741824 },
  "databasePool": { "active": 3, "max": 10 },
  "httpRequests": { "total": 1234, "meanMs": 12.5, "maxMs": 340.0, "clientErrors": 17, "serverErrors": 2 },
  "version": "0.0.1-SNAPSHOT"
}
```

- `status` / `database`: codul din `health` (global și componenta `db`): `UP`, `DOWN`, `OUT_OF_SERVICE` sau `UNKNOWN`;
- `memory`: heap JVM (`jvm.memory.used` / `jvm.memory.max`, `area=heap`);
- `databasePool`: `hikaricp.connections.active` / `.max`; `null` dacă pool-ul nu publică metrici;
- `httpRequests`: din timerul `http.server.requests`, de la pornire; `clientErrors`/`serverErrors` după tagul `outcome` (4xx / 5xx). `meanMs` și `maxMs` sunt `null` cât timp nu există cereri. `maxMs` este maximul Micrometer pe o fereastră recentă (~2 minute), nu de la pornire;
- `version`: `build.version` din `info`, altfel `"unknown"`.

O metrică lipsă dă `null` sau `0`, niciodată eroare. Răspunsul nu conține URL-ul bazei de date, variabile de mediu, parole, configurare sau căi de fișiere (verificat de `SystemStatusIntegrationTest`).

**Request id:**
- fiecare răspuns are antetul `X-Request-Id`;
- un `X-Request-Id` trimis de client se păstrează dacă are 1–64 de caractere `A-Z a-z 0-9 . _ -`; altfel se generează un UUID;
- id-ul apare pe fiecare linie de log a cererii (MDC `requestId`) și într-o linie de acces per cerere: metodă, cale fără query string, status, durată.

**Loguri JSON:** implicit logurile sunt text, cu `[requestId]` pe fiecare linie. Pentru JSON structurat, o linie per eveniment, cu `requestId` ca câmp:

```powershell
$env:LOGGING_STRUCTURED_FORMAT_CONSOLE = "logstash"   # sau ecs, gelf
```

Proprietatea corespunzătoare este `logging.structured.format.console`.

**Date sensibile:**
- logurile nu conțin corpuri de cerere sau răspuns, antete ori query string-uri, deci nici parole, token-uri JWT, numere de document sau coduri QR (verificat de `MonitoringIntegrationTest`);
- `spring.jpa.show-sql` e acum oprit implicit; `SHOW_SQL=true` îl pornește pentru depanare. Afișează doar SQL-ul cu `?`, fără valori, și ocolește formatul JSON.

## Recomandări hibride de zbor (Phase 8)

`POST /api/v1/flights/recommendations` este public și reutilizează căutarea bookable existentă; nu cere cont. Primește datele de căutare, constrângeri și preferințe. Exemplu:

```json
{
  "origin": "OTP",
  "destination": "CDG",
  "departureDate": "2027-03-15",
  "passengers": 1,
  "priority": "CUSTOM",
  "maxBudget": 250.00,
  "maxDurationMinutes": 600,
  "maxStops": 1,
  "preferredAirlineIds": [2, 5],
  "baggagePreference": "ANY",
  "weights": { "price": 0.45, "duration": 0.30, "stops": 0.20, "baggage": 0.05 },
  "maxResults": 5
}
```

Prioritățile prestabilite sunt `BEST_OVERALL`, `CHEAPEST`, `FASTEST`, `FEWEST_STOPS` și `CHECKED_BAGGAGE`; `CUSTOM` cere toate cele patru ponderi. Ponderile trebuie să fie finite și nenegative, iar suma lor trebuie să fie pozitivă; Java le normalizează la suma 1. Dacă nu sunt furnizate, `BEST_OVERALL` folosește 0.40 preț, 0.30 durată, 0.20 opriri și 0.10 bagaj. `maxBudget` este per pasager și în moneda tarifelor returnate. Pentru a evita comparații valutare incorecte, request-urile ale căror tarife eligibile folosesc monede diferite sunt respinse; conversia valutară nu este disponibilă. Companiile preferate sunt un criteriu de departajare, nu un filtru obligatoriu. `CHECKED_BAG_INCLUDED` cere un tarif cu bagaj de cală inclus.

Formula folosește min-max normalization pe candidații eligibili pentru preț, durată, opriri și bagaj (0 = mai bun, 1 = mai slab), apoi însumează valorile cu ponderile normalizate. Scorul mai mic este mai bun. Egalitățile se departajează după companie preferată, preț, durată, opriri, ora plecării și ID-ul itinerariului. Rezultatele includ poziția, scorul, valorile normalizate, categoriile `BEST_OVERALL`, `CHEAPEST`, `FASTEST`, `FEWEST_STOPS` și `CHECKED_BAGGAGE_INCLUDED`, un itinerariu complet din baza de date, tariful ales, toate tarifele disponibile și explicația.

Explicațiile deterministe Java sunt întotdeauna disponibile. Integrarea externă este opțională și implicit dezactivată. Ea folosește un endpoint compatibil OpenAI Chat Completions, face o singură cerere pentru cel mult cinci rezultate și poate fi configurată prin variabile de mediu:

```text
LLM_ENABLED=true
LLM_PROVIDER=openai-compatible
LLM_BASE_URL=https://api.openai.com/v1
LLM_MODEL=gpt-4o-mini
LLM_API_KEY=<cheia furnizată în mediul local>
LLM_TIMEOUT_MS=2500
```

Nu introduce cheia în fișierele sursă sau în Git. Modelul primește doar atributele reale necesare explicației și poate alege coduri de motive; Java validează codurile față de zboruri și tarife, apoi compune textul. Modelul nu calculează prețuri, scoruri sau poziții. La lipsa cheii, rate limit, timeout sau răspuns invalid, endpoint-ul întoarce recomandările cu explicații Java.
