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

`POST /api/v1/bookings` creează atomic o rezervare `PENDING`, snapshot-uri de tarif și add-on și blochează locurile timp de 15 minute. Identitatea clientului este preluată din JWT; nu se trimite `userId` în corp. Se trimit până la nouă pasageri și unul sau două itinerarii (dus și întors), iar pentru fiecare segment exact câte un loc pentru fiecare pasager (indexurile pasagerilor încep de la zero). Exemplu de structură:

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

Pentru a afișa harta, folosește `GET /api/v1/flights/{flightId}/segments/{segmentId}/seats`; răspunsul indică `available` pentru fiecare loc și nu include date despre pasagerii care l-au ocupat. Adaugă sau schimbă selecția existentă prin `/api/v1/booking-flights/{bookingFlightId}/segments/{segmentId}/seats`; prețul trimis de client nu este folosit, iar schema nu definește tarife pentru locuri. Add-on-urile globale cumpărabile și prețurile lor reale sunt expuse prin `/api/v1/addons`; serviciile asociate zborurilor (`flight_services`) nu au preț și tabel de snapshot în rezervare, deci sunt informații incluse, nu elemente taxabile.

Inițiază plata simulată cu `POST /api/v1/bookings/{bookingId}/payments` și `{ "paymentMethod": "CARD" }` sau metoda simulată acceptată de enum. Procesează rezultatul folosind `POST /api/v1/payments/{paymentId}/simulate` și `{ "successful": true }`. Succesul confirmă rezervarea și răspunsul include PNR; eșecul marchează plata `FAILED`, rezervarea `CANCELLED` și eliberează locurile. O rezervare pending neplătită expiră după 15 minute. Istoricul clientului este `GET /api/v1/bookings`, detaliile sunt `GET /api/v1/bookings/{id}`, iar anularea eligibilă este `POST /api/v1/bookings/{id}/cancel`.

Schema curentă nu conține gen sau date de contact distincte pentru pasager, nici date pentru QR/boarding pass. Fluxul păstrează doar câmpurile deja modelate (nume, data nașterii, pașaport și naționalitate); nu generează QR sau boarding pass până la o eventuală migrare aprobată.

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
