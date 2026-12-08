# Baza de date și date demonstrative

Acest director conține schema pentru instalări noi, date demonstrative și migrarea de la schema inițială:

- `schema.sql` — schema curentă, inclusiv itinerariile și etapele de zbor.
- `V2__flight_segments.sql` — migrare unică pentru baze de date existente create cu schema inițială.
- `V3__recurring_schedules_baggage_and_seat_pricing.sql` — migrare pentru programări, bagaje și prețurile locurilor.
- `V4__airline_owned_descriptive_services.sql` — adaugă proprietarul opțional al serviciilor descriptive; serviciile existente rămân globale.
- `V5__restore_global_services.sql` — reasociază idempotent toate serviciile globale la toate zborurile existente, păstrând asocierile deja existente.
- `V6__paid_onboard_services.sql` — adaugă servicii de bord în catalogul Addon și completează prețurile lipsă per zbor fără să suprascrie prețurile existente.
- `V7__platform_admin_account_status.sql` — adaugă `users.active` pentru suspendarea conturilor din Platform Admin; toate conturile existente primesc implicit `TRUE`.
- `data.sql` — seed demonstrativ, cu date dinamice și chei stabile pentru rerulare.

Nu executa `schema.sql` peste o bază existentă. Scriptul de migrare adaugă structura și păstrează rândurile existente.

Cu Docker (`docker compose up --build`, vezi README-ul din rădăcină), aceeași ordine de instalare nouă e aplicată automat de `docker/mysql/initdb/01-flight-platform.sh`, într-un container cu volum propriu, doar la prima pornire. O migrare nouă trebuie adăugată și în lista din acel script.

## Import cu MySQL Workbench

### Instalare nouă

1. Deschide o conexiune MySQL și verifică schema selectată.
2. Deschide `schema.sql` și execută-l pentru a crea baza/tabelele pentru o instalare nouă.
3. Deschide `V3__recurring_schedules_baggage_and_seat_pricing.sql` și execută-l o singură dată.
4. Deschide `V4__airline_owned_descriptive_services.sql` și execută-l o singură dată.
5. Deschide `V5__restore_global_services.sql` și execută-l; scriptul poate fi rerulat fără a crea duplicate.
6. Deschide `V6__paid_onboard_services.sql` și execută-l; păstrează prețurile de add-on existente.
7. Rulează, în ordine, V10, V11, V12, `V13__seat_pricing_optional_seats.sql` și `V14__online_checkin.sql` (V7 și V8 nu sunt necesare: coloanele lor sunt deja în `schema.sql`).
8. Deschide `data.sql` și execută seed-ul.
9. Deschide `recurring_schedules.sql` și execută programele fictive recurente.
10. Opțional, pentru demo-ul de check-in online: deschide `demo_checkin.sql` și execută-l (vezi „Rezervări demo pentru check-in”).
11. Pornește backend-ul pentru a materializa zborurile datate și rezervabile.

### Bază existentă cu schema inițială

1. Fă o copie de siguranță și verifică baza `flight_booking_db` selectată.
2. Deschide și execută **o singură dată** `V2__flight_segments.sql`.
3. Deschide și execută **o singură dată** `V3__recurring_schedules_baggage_and_seat_pricing.sql`.
4. Deschide și execută **o singură dată** `V4__airline_owned_descriptive_services.sql`.
5. Deschide și execută `V5__restore_global_services.sql`; îl poți rerula în siguranță.
6. Deschide și execută `V6__paid_onboard_services.sql`; acesta completează numai prețurile de zbor care lipsesc.
7. Deschide și execută **o singură dată** `V7__platform_admin_account_status.sql`; conturile existente rămân active.
8. Deschide și execută `data.sql`, apoi `recurring_schedules.sql`.
9. Pornește backend-ul pentru generarea instanțelor recurente.
10. Verifică mesajele din panoul **Action Output**, apoi numărul de zboruri, etape și locuri din schema selectată.

Migrarea nu șterge tabele sau date. MySQL face commit implicit pentru unele operații DDL; dacă migrarea se oprește din cauza unei erori, nu o relua automat. Verifică structura deja aplicată și remediază manual înainte de continuare.

`V4` urmează convenția de nume Flyway, dar proiectul curent nu include Flyway și nu execută migrarea automat. Ruleaz-o o singură dată manual în MySQL Workbench după V3. `airline_id` este nullable, deci rândurile existente rămân servicii globale. Indexul unic folosește o coloană generată cu valoarea 0 pentru catalogul comun și ID-ul airline-ului pentru serviciile proprii: numele globale rămân unice, iar două airline-uri pot folosi același nume. `V4` trebuie aplicată înainte de V5. `V5` este DML idempotent și poate fi rerulată pentru a asocia serviciile globale existente cu toate zborurile existente. Niciuna dintre migrări nu a fost executată de această schimbare.

`V7` este necesară doar pentru o bază existentă. Proiectul nu aplică automat migrările, deci înainte de a reporni aplicația după actualizare, execută `V7__platform_admin_account_status.sql` o singură dată în MySQL Workbench; altfel Hibernate `validate` va semnala lipsa coloanei `users.active`. Pentru instalări noi, `schema.sql` include deja coloana și V7 trebuie omisă.

### V11 — verificarea orelor pe UTC (audit 03, A-05)

`V11__utc_time_checks.sql` scoate verificările `arrival_time > departure_time` de pe `flights` și `flight_segments`. Orele din aceste coloane sunt locale fiecărui aeroport, așa că un zbor scurt spre vest (OTP 10:00 → CDG 09:30, adică 30 de minute reale) era refuzat. În locul lor, V11 adaugă pe segmente `chk_flight_segment_utc_times CHECK (arrival_time_utc > departure_time_utc)`. Aplicația completează coloanele `*_utc` la fiecare creare sau editare de zbor.

- **Ordine:** necesită V3 (coloanele `*_utc`). La o instalare nouă, rulează V11 după `schema.sql` și V3.
- **Rerulare:** scriptul poate fi rulat de mai multe ori; fiecare pas verifică întâi starea curentă.
- **Siguranță:** CHECK-ul nou se adaugă înaintea ștergerii celor vechi. Dacă un rând îl încalcă, MySQL oprește scriptul cu eroarea 3819 și nimic nu e scos. Rândurile problemă sunt listate de pasul 2.
- **Date corectate:** 11 rânduri din 2027-03-28 (trecerea la ora de vară), cu gărzi pe valorile vechi.
- **NULL:** rândurile cu `*_utc` NULL (seed-ul din `data.sql`, zboruri create de versiuni mai vechi) rămân NULL; CHECK-ul le acceptă.
- În Workbench, lasă dezactivată opțiunea „Continue on SQL script error” (implicit), ca scriptul să se oprească la prima eroare.

### V12 — orarele gestionate de administratorul companiei (audit 03, M-3)

`V12__schedule_management.sql` este aditivă:

- `flight_schedules.created_by_user_id` (nullable, FK spre `users`, `ON DELETE SET NULL`): cine a creat orarul din ecranul de administrare; orarele din seed rămân cu NULL.
- `flight_schedules.version` (`BIGINT NOT NULL DEFAULT 0`): blocare optimistă; doi administratori nu își pot suprascrie modificările.
- indexul `idx_flight_schedules_airline (airline_id, active)` pentru lista din administrare.
- `flights.schedule_detached` (`BOOLEAN NOT NULL DEFAULT FALSE`): devine TRUE când un zbor generat e editat manual; modificările orarului nu-l mai ating.

- **Ordine:** necesită V3 (tabela `flight_schedules`). La o instalare nouă, rulează V12 după V11.
- **Rerulare:** fiecare coloană, cheie și index se adaugă doar dacă lipsește.
- **Date:** niciun rând existent nu se modifică.

### V13 — locuri cu tarif și opționale (check-in online, faza 1)

`V13__seat_pricing_optional_seats.sql` este aditivă (designul: `docs/features/checkin-design.md`):

- `aircraft.standard_seat_price` (`DECIMAL(10,2) NOT NULL DEFAULT 8.00`, `CHECK >= 0`): prețul unui loc STANDARD. Un loc costă acest preț plus suprataxa existentă (`aircraft_seats.additional_price`). Backfill: 10.00 pe aeronavele 3-4-3 (culoare `C,G`, A350, 787), 8.00 pe celelalte.
- `addons.code` (`VARCHAR(40)`, `UNIQUE`, nullable): codul stabil al unui add-on de sistem. Backfill: `PRIORITY_BOARDING` pe add-on-ul Priority boarding (după `seed_key`, altfel după nume).
- `airports.country_code` (`CHAR(2)`, nullable în bază, obligatoriu în API): cod ISO-3166 alpha-2. Backfill după numele celor 13 țări folosite. Aeroporturile rămase fără cod sunt listate la final și se completează din Platform Admin → Airports.
- `booking_flights.cabin_class` (`ENUM`, `NOT NULL DEFAULT 'ECONOMY'`): cabina în care se numără un pasager fără loc. Rândurile existente devin ECONOMY.

- **Ordine:** necesită V3 și V12. La o instalare nouă, rulează V13 după V12 și **înainte de `data.sql`** (seed-ul completează `country_code`, `standard_seat_price` și codul Priority).
- **Rerulare:** fiecare coloană, cheie și CHECK se adaugă doar dacă lipsește; backfill-ul prețului rulează doar când coloana e creată, deci un preț schimbat ulterior de airline admin nu e suprascris.
- **Date:** rezervările existente nu se modifică (`booking_seats.seat_price` și `bookings.total_price` rămân snapshot-uri).

### V14 — check-in online (faza 2)

`V14__online_checkin.sql` este aditivă (designul: `docs/features/checkin-design.md`, §3 și §17):

- tabele noi: `checkins` (o sesiune per direcție a rezervării, cu declarațiile și `version` pentru lock optimist), `checkin_passengers` (confirmarea și documentul de călătorie, doar la direcții internaționale), `checkin_orders` și `checkin_order_items` (coșul de extra-uri: locuri și add-on-uri, cu `idempotency_key` unic), `boarding_passes` (grup, număr de ordine unic pe segment, ora de îmbarcare, locul ca snapshot, token unic);
- `booking_seats.status` (`HELD`/`ASSIGNED`, implicit `ASSIGNED`), `held_until`, `source` (`BOOKING`/`CHECKIN_PAID`/`CHECKIN_PRIORITY`/`CHECKIN_AUTO`, implicit `BOOKING`) și `checkin_order_item_id`: un loc din coșul de check-in e `HELD` până la `held_until`;
- `booking_addons.checkin_order_id` și `payments.checkin_order_id`: extra-urile și plățile cumpărate la check-in (NULL pentru tot ce s-a cumpărat la rezervare);
- `flight_segments.gate` (`VARCHAR(8)`, nullable): poarta setată de companie; NULL = poartă simulată pe boarding pass.

- **Ordine:** necesită V13. La o instalare nouă, rulează V14 după V13. Rezervările demo de check-in sunt într-un script separat, `demo_checkin.sql`, rulat după `data.sql`.
- **Rerulare:** tabelele se creează doar dacă lipsesc; fiecare coloană, cheie și index se adaugă doar dacă lipsește. Rezultatul 3 arată toate locurile existente ca `ASSIGNED` / `BOOKING`.
- **Date:** niciun rând existent nu se modifică (locurile, add-on-urile, plățile și totalurile rămân la fel).

## Modelul etapelor

Un rând `flights` reprezintă itinerariul complet tarifat și rezervabil. `flight_segments` conține etapele în ordine, cu transportatorul, aeronava, aeroporturile, numărul zborului și orele proprii fiecărei etape. O rută directă are o etapă; o conexiune are două sau mai multe. Itinerariile noi trebuie să aibă continuitate între aeroporturi și un interval de conexiune între 30 de minute și 24 de ore.

`flights.number_of_stops` este păstrat pentru compatibilitate și sincronizat ca numărul etapelor minus unu. `itinerary_complete` permite filtrarea zborurilor istorice care nu pot fi reconstruite fidel.

Migrarea creează câte o etapă pentru fiecare zbor vechi cu `number_of_stops = 0`. Pentru zborurile vechi cu opriri, nu inventează aeroporturi: le păstrează fără etape și le marchează `itinerary_complete = FALSE`. Aceste zboruri nu apar în căutarea rezervabilă și nu acceptă rezervări până când un administrator nu adaugă datele reale ale etapelor.

La locuri, `booking_seats.flight_segment_id` face selecția per etapă. Astfel, un pasager poate folosi locuri și aeronave diferite pe segmente diferite. Înregistrările legacy pentru itinerarii nerezolvate pot avea `flight_segment_id = NULL` și rămân păstrate.

## Setul demonstrativ curent

La import pe o bază goală, seed-ul produce:

| Tabel | Rânduri seed |
|---|---:|
| `airlines` | 6 |
| `airports` | 20 |
| `aircraft` | 9 |
| `aircraft_seats` | 1.380 |
| `users` | 8 |
| `services` | 5 |
| `addons` | 11 (4 catalog extras, 4 paid onboard services, 3 baggage weights) |
| `flights` | 130 itinerarii |
| `flight_segments` | 150 etape |
| `flight_fares` | 390 |
| `flight_services` | aproximativ 400 asocieri |
| `flight_addon_prices` | până la 1.430 prețuri per zbor pentru cele 130 de itinerarii demo |
| `bookings`, `passengers`, `booking_flights`, `booking_seats`, `booking_addons`, `payments` | 0 (rezervările demo de check-in vin din `demo_checkin.sql`) |

Rutele includ zboruri interne (`OTP–CLJ`, `OTP–TSR`, `OTP–IAS`) și internaționale către Londra (LHR/LGW), Paris (CDG/ORY), Frankfurt, Roma, Milano, Bruxelles, Amsterdam, Viena, Madrid, Barcelona, Istanbul, Dubai și New York. Fiecare rută are sensul invers; OTP–CLJ are opțiuni TAROM și Wizz Air. Rețeaua recurentă adaugă mai multe alternative pe rutele principale, inclusiv itinerarii cu escală prin FRA, IST, VIE și OTP. Segmentele, orele, escalele și tarifele sunt păstrate separat pentru fiecare sens.

Datele de plecare sunt calculate la import din `CURDATE()` cu offset-uri de 7, 35, 63, 91 și 119 zile (aproximativ patru luni). Datele sunt viitoare la fiecare rulare, iar orele sunt `DATETIME` fără fus orar, în același format folosit de schema aplicației.

## Rerulare și identificatori

În tabelele curente, `airlines.code`, `airports.iata_code`, `aircraft.registration_number`, `users.email`, `services.name` și cheia compusă a `flight_services` sunt constrângeri unice existente. Schema extinsă adaugă chei unice nullable `seed_key` la `flights`, `flight_fares` și `addons`; `flight_segments` are cheie unică pe itinerariu și ordine.

Seed-ul folosește chei stabile `DEMO-*` și `INSERT ... ON DUPLICATE KEY UPDATE`, deci o rerulare actualizează zborurile demonstrative în aceleași sloturi în loc să le dubleze. Sloturile se deplasează relativ la data curentă. Programul și segmentele unui itinerariu deja referit din `booking_flights` nu sunt deplasate, pentru a nu modifica rezervări existente. Datele demonstrative cunoscute din seed-ul precedent sunt asociate cheilor noi pentru zborurile directe și tarifele lor; vechiul OTP–DXB cu oprire rămâne păstrat și incomplet.

Nu adăuga manual zboruri cu aceleași `seed_key`-uri `DEMO-*`. Upsert-ul actualizează referințele cu aceleași chei naturale și utilizatorii cu emailurile demonstrative.

## Conturi demonstrative

| Rol | Email | Parolă demonstrativă |
|---|---|---|
| CUSTOMER | `customer.demo@example.com` | `DemoPass123!` |
| CUSTOMER | `customer.alex@example.com` | `DemoPass123!` |
| AIRLINE_ADMIN | `admin.tarom@example.com` | `DemoPass123!` |
| AIRLINE_ADMIN | `admin.wizz@example.com` | `DemoPass123!` |
| AIRLINE_ADMIN | `admin.lufthansa@example.com` | `DemoPass123!` |
| AIRLINE_ADMIN | `admin.airfrance@example.com` | `DemoPass123!` |
| AIRLINE_ADMIN | `admin.turkish@example.com` | `DemoPass123!` |
| PLATFORM_ADMIN | `admin.platform@example.com` | `DemoPass123!` |

Parolele sunt hash-uri PBKDF2 în formatul folosit de `UserService`; conturile și parola sunt doar pentru demonstrație.

### Rezervări demo pentru check-in (V14) — `demo_checkin.sql`

Scriptul separat `demo_checkin.sql` creează patru zboruri TAROM dedicate (`DEMO-CHECKIN-FLIGHT-*`: RO951, RO953, RO955, RO956, cu etapă, tarif rambursabil, servicii și oferte de add-on) și, pentru `customer.demo@example.com`, patru rezervări plătite, cu ore relative la ora curentă. Nu atinge alte zboruri sau rezervări.

- **Necesită:** V14 aplicată și `data.sql` rulat (companii, aeronava YR-ROA, aeroporturi, utilizatori, add-on-uri).
- **Rulare:** în MySQL Workbench, deschide `demo_checkin.sql` și execută-l. Se poate rerula oricând.

| Rezervare | Zbor | Ce arată |
|---|---|---|
| `DEMO-CHECKIN-1` | OTP–CLJ peste ~20 h, 2 pasageri fără loc | check-in deschis, intern (fără document), locuri plătite sau atribuite automat |
| `DEMO-CHECKIN-2` | OTP–CDG peste 10 zile, ambii cu Priority Boarding | check-in timpuriu (priority), document cerut (pașaport sau buletin, ruta e în UE) |
| `DEMO-CHECKIN-3` | dus OTP–CDG peste ~21 h, întors CDG–OTP peste 15 zile, Priority doar la primul pasager | dusul e deschis, întoarcerea nu încă (nu toți pasagerii au Priority) |
| `DEMO-CHECKIN-4` | OTP–CLJ peste ~20 h, check-in deja făcut | boarding pass-uri (12A/12B, grupul 2), anularea blocată cu motivul `CHECKED_IN` |

Rezervările se inserează o singură dată (după `booking_reference` și verificări `NOT EXISTS`); ce faci în aplicație (check-in, locuri, anulări) rămâne. O rerulare mută doar orele celor patru zboruri (și orele de îmbarcare) relativ la ora curentă, ca demo-ul să rămână utilizabil. Orele locale folosesc tabelele de fus orar MySQL dacă sunt încărcate; altfel, offset-ul serverului MySQL (presupus în România).

## Programe recurente și instanțe datate

Pentru o bază deja migrată până la V7, aplică doar noua migrare aditivă `V8__passenger_phone_and_aircraft_seat_inventory.sql`; nu rerula V2–V7. Pentru o instalare nouă, folosește schema actualizată și aplică migrările în ordine. Proiectul nu rulează SQL-ul automat, iar aplicația păstrează `ddl-auto=validate`. Migrarea V8 adaugă telefonul pasagerului ca nullable pentru păstrarea înregistrărilor istorice, remediază categoriile și prețurile locurilor EI-DAA doar dacă locurile nu sunt asociate cu rezervări și marchează zborurile trecute SCHEDULED ca COMPLETED fără a elimina rezervări ori plăți.

`recurring_schedules.sql` definește 88 de programe fictive săptămânale, la intervale și zilnice pentru un network cu 20 de aeroporturi, inclusiv rute inverse și itinerarii cu una sau două segmente. Include Wizz Air, Ryanair, TAROM, Lufthansa, Air France și Turkish Airlines. OTP–FRA are opțiuni TAROM și Lufthansa; OTP–LHR are variantă directă și conexiune prin IST. CLJ–DXB și DXB–CLJ au programe de retur prin IST. Programele adiționale sunt configurate pentru a menține maximum patru rute de itinerariu pe perechea origine/destinație pentru fiecare zi; verificarea statică găsește cel mult trei programe pe direcție. Generatorul existent materializează fiecare apariție în tabelele `flights`, `flight_segments`, `flight_fares` și `flight_addon_prices` pe orizontul configurat (implicit 120 de zile). Toate programările, prețurile și operatorii din seed sunt fictivi și nu reprezintă oferte reale. Cheia unică `(schedule_id, schedule_date)` previne dublurile.

### Import în MySQL Workbench

1. Selectează `flight_booking_db` și verifică schema înainte de import.
2. Rulează V3 o singură dată, după V2 (sau după schema inițială dacă V2 este deja aplicată).
3. Rulează `data.sql`, apoi `recurring_schedules.sql`.
4. Pornește backend-ul; acesta generează zborurile viitoare. Nu este nevoie să inserezi manual instanțele datate.

### Calendar și date alternative

- `GET /api/v1/flights/calendar?origin=OTP&destination=FCO&month=2026-12&passengers=1&cabinClass=ECONOMY` întoarce fiecare zi a lunii. `cheapestPrice` este `null` când nu există itinerariu disponibil.
- `GET /api/v1/flights/alternatives?origin=OTP&destination=FCO&departureDate=2026-12-15&passengers=1&cabinClass=ECONOMY&windowDays=7` întoarce zilele bookable apropiate, înainte și după data cerută, în ordinea distanței.

Ambele folosesc tarifele de bază și locurile efectiv disponibile. Tariful de bază include automat un obiect personal de 40 × 30 × 20 cm. Bagajele de cală de 10, 20 și 25 kg sunt extra opționale cu preț per zbor; prețul este salvat pentru instanța zborului și apoi ca snapshot la rezervare. Categoriile și costurile locurilor sunt date de `aircraft_seats`.

Serviciile de bord preconfigurate (masă, Wi-Fi, îmbarcare prioritară și entertainment) sunt produse plătite din catalogul `addons`, cu câte un preț salvat pentru fiecare zbor în `flight_addon_prices`. Valorile inițiale (12 €, 8 €, 15 € și 6 €) sunt doar prețuri demonstrative fictive și pot fi schimbate per zbor din Pricing & Services. Noile zboruri primesc automat toate opțiunile plătite din catalog; crearea unui nou add-on îl configurează pentru zborurile rezervabile existente. Selectarea locului rămâne în harta de locuri, unde tarifele locurilor sunt gestionate separat, pentru a evita dublarea taxării.

### Hartă locuri și bilete demo

`GET /api/v1/flights/{flightId}/segments/{segmentId}/seats` întoarce layout-ul real din aeronava segmentului, inclusiv rând, coloană, categorie, preț și disponibilitate. `GET /api/v1/flights/{flightId}/addons` întoarce bagajele și prețurile configurate pentru acel zbor. Detaliile unei rezervări confirmate includ cod QR per pasager și segment; payload-ul conține doar referințe și starea demo. Codul nu reprezintă un boarding pass acceptat de aeroporturi reale.

