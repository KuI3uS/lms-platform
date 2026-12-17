# EduHub — darmowe egzaminy i przegląd zabezpieczeń

Data: 17 grudnia 2026 r. Pakiet: darmowe egzaminy i uszczelnienie oceniania.

## Zakres

Przegląd kodu backendu i interfejsu egzaminów oraz lokalne testy automatyczne,
w tym testy repozytoriów na H2. To nie jest pełny audyt całej aplikacji ani
test penetracyjny produkcji. Nie testowano kont rzeczywistych uczniów i nie
zmieniano ich odpowiedzi, wyników, blokad ani historii.

## Dostęp bez zakupu kursu

- Sprawdziany udostępnione przez administratora są dostępne dla każdej
  zalogowanej osoby, niezależnie od ceny lub abonamentu kursu.
- Testy treningowe mają osobny katalog egzaminacyjny, niezależny od listy
  zakupionych kursów. Katalog nie udostępnia treści lekcji ani prywatnych pul.
- Płatne lekcje nadal wymagają zakupu lub aktywnego dostępu. Nie zmieniono
  wspólnego mechanizmu uprawnień do materiałów kursu.
- Logowanie, publikacja kursu, język treści, otwarcie sprawdzianu, limit czasu,
  liczba podejść i blokada po trzech zgłoszonych opuszczeniach nadal obowiązują.
- Egzaminy językowe nie wymagają zakupu samego testu, ale zachowują wcześniejsze
  warunki poziomu i ukończenia materiału dla egzaminów końcowych/certyfikacji.
- Zwykłe quizy wewnątrz płatnej lekcji nie są tym samym co darmowe egzaminy
  na stronie `/exams`; nie odblokowano przez nie płatnych materiałów.

## Potwierdzone problemy i poprawki

### Wysokie ryzyko: alternatywne sprawdzanie odpowiedzi egzaminacyjnych

Starszy endpoint sprawdzania quizów sprawdzał dostęp do wskazanego modułu,
ale nie powiązanie przesłanych pytań z tym modułem ani prywatny charakter puli.
Zwracał liczbę poprawnych odpowiedzi również dla takich nieprawidłowych żądań.
Mogło to umożliwić odpytywanie o poprawność odpowiedzi poza właściwym podejściem.

Poprawka odrzuca pytania z innego modułu, pytania prywatne lub wycofane oraz
próby użycia zwykłego oceniania dla modułu będącego sprawdzianem. Nie zwraca
klucza odpowiedzi ani szczegółowego powodu odrzucenia poszczególnej opcji.
Prywatne pytania są dodatkowo wykluczone z treningu i zwykłego odczytu modułu
nawet w razie błędnie ustawionej flagi `examOnly` w module sprawdzianu.

### Zawyżanie zwykłego wyniku przez duplikaty

Starszy mechanizm akceptował wielokrotnie to samo pytanie i liczył każdy wpis.
Obecnie odrzuca powtórzenia, puste lub nieprawidłowe dane i zbyt duże paczki.
Dotyczyło to starego oceniania quizów, nie nowego oceniania `CLASS_TEST`.

### Niespójność widoczności po cofnięciu publikacji kursu

Lista nie pokazywała sprawdzianów z kursu-szkicu, ale bezpośrednia obsługa już
rozpoczętego podejścia sprawdzała tylko otwarcie sprawdzianu. Ujednolicono
sprawdzanie publikacji w dostępie do podejścia, szybkim odświeżaniu statusu i
historii ucznia. Historia administratora pozostaje dostępna; niczego nie usuwano.

## Co chroni obecny mechanizm CLASS_TEST

- Przeglądarka otrzymuje tylko wylosowany zestaw, bez pola poprawności opcji.
  Sam odczyt danych właściwego podejścia nie ujawnia klucza odpowiedzi.
- Pula importu i operacje administracyjne są chronione rolą administratora.
- Serwer sprawdza właściciela podejścia oraz przynależność pytania i odpowiedzi.
- Wynik wylicza serwer. Przesłany przez klienta licznik opuszczeń nie zastępuje
  zdarzeń zapisanych przez serwer w formalnym sprawdzianie.
- Termin zakończenia i blokada są zapisane na serwerze. Odświeżenie nie resetuje
  zegara. Zmiana zegara komputera nie przedłuża autorytatywnego terminu.
- Zapisy i zakończenie formalnego podejścia korzystają z blokad transakcyjnych.
  Ponowione zgłoszenie tego samego zdarzenia nie nalicza kolejnej kary.
- Losowane są pytania i kolejność odpowiedzi. Kolejność jest zapamiętana na czas
  podejścia, żeby po odświeżeniu nie przestawiać odpowiedzi ucznia.
- Zamknięty sprawdzian nie udostępnia uczniowi podejścia, wyniku ani omówienia
  przez bezpośredni link. Reset administratora zachowuje historię.
- Szczegółowe omówienie z prawidłowymi odpowiedziami wymaga publikacji przez
  administratora; trwające podejście nie otrzymuje takiego omówienia.

## Ograniczenia, których strona WWW nie eliminuje

1. Zdarzenia `visibilitychange`, `blur` i `pagehide` informują o stanie strony,
   nie o tym, jaka aplikacja lub witryna została otwarta. Obecny kod nie wymusza
   pełnego ekranu i nie obsługuje `fullscreenchange`. Samo F11 nie jest dowodem
   ściągania. Przejście do innego okna może wywołać utratę aktywności, lecz nie
   należy traktować tego jako niezawodnej blokady innych aplikacji.
2. Sygnały wysyła kod na komputerze ucznia. Zmodyfikowany klient lub blokowanie
   zgłoszeń może je ominąć. Przestawienie licznika w interfejsie nie kasuje
   zapisanych kar, ale serwer nie odtworzy zdarzenia, którego nigdy nie otrzymał.
3. Krótkie przeniesienie aktywności okna ma jednosekundową tolerancję, aby
   ograniczyć fałszywe ostrzeżenia. Ukrycie karty jest obsługiwane osobno.
4. Strona nie wykrywa drugiego telefonu, zewnętrznej pomocy, fotografowania
   ekranu ani współpracy uczniów. Losowanie ogranicza użyteczność kopiowania
   liter A–D, ale nie uniemożliwia przekazywania treści odpowiedzi.
5. Jedno podejście i 60-minutowa blokada są przypisane do konta, nie tożsamości
   człowieka. Otwarta rejestracja i darmowe sprawdziany umożliwiają nowe podejście
   z nowego konta. Nie dodano ograniczeń rejestracji/IP, których użytkownik
   wcześniej nie chciał.
6. Publikacja omówienia celowo ujawnia odpowiedzi po zakończeniu. Ukrycie
   omówienia później nie usuwa zapamiętanych lub sfotografowanych odpowiedzi.

## Zalecenia dla sprawdzianów ocenianych

- Zachować darmowy udział, ale rozważyć przypisywanie sprawdzianu do wcześniej
  zatwierdzonych kont klasy lub imiennej listy. Darmowy nie musi oznaczać dostępu
  z dowolnego nowo utworzonego konta. To wymaga osobnej decyzji produktowej.
- Stosować nadzór w sali. Mocniejsze ograniczenie aplikacji wymaga zarządzanego
  urządzenia/trybu kiosku lub dedykowanej przeglądarki egzaminacyjnej, nie samego F11.
- Nie traktować utraty aktywności jako pewnego dowodu oszustwa. Zachować możliwość
  resetu po awarii i rozpatrzenia ostrzeżeń przez nauczyciela.
- Publikować omówienia dopiero po zakończeniu sprawdzianu dla całej grupy.
  Dla kolejnych grup używać nowej lub odpowiednio zaktualizowanej puli.
- Nie dodawać pozornej ochrony przez blokowanie prawego przycisku, kopiowania
  czy skrótów klawiaturowych. Nie zabezpiecza to klucza ani komputera ucznia.

## Weryfikacja

Nowe testy odtworzyły brakujące zabezpieczenia starego oceniania przed poprawką
(7 nieudanych testów zabezpieczeń na 8 przypadków). Po poprawkach sprawdzono:
darmowy dostęp przy różnych modelach opłat, zachowanie blokady płatnych lekcji,
prywatność puli, kontrolę uprawnień administratora, własność podejść, ocenianie,
ostrzeżenia, wygaśnięcie czasu, zamykanie, reset i zapytania do rzeczywistej bazy H2.
Przeprowadzono też testy klienta ostrzeżeń/licznika czasu i kompilację interfejsu.
Wersja wydzielona do publikacji: 75 testów backendu i 8 testów klienta zakończonych powodzeniem;
`npm run build` również zakończone powodzeniem.
Szczegóły wyników: raporty Surefire w `lms-inf-platform/target/surefire-reports`.

## Źródła dotyczące ograniczeń przeglądarki i autoryzacji

- [MDN — Page Visibility API](https://developer.mozilla.org/en-US/docs/Web/API/Page_Visibility_API)
- [MDN — Fullscreen API](https://developer.mozilla.org/en-US/docs/Web/API/Fullscreen_API/Guide)
- [OWASP — Authorization Cheat Sheet](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html)
