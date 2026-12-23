# Abonament INF.02 w Stripe

Istniejąca integracja obsługuje abonament kursu rozpoznanego po kodzie INF.02 w nazwie lub tytule. Nie wymaga nowego konta Stripe, zmiany ceny ani migracji treści. Zachowuje dotychczasowe płatności innych kursów. Tryb MONTHLY_OPTIONS nadal korzysta ze Stripe.

## Konfiguracja produkcyjna

Na usłudze backendu `lms-platform-1` muszą obowiązywać:

- `STRIPE_API_KEY`: klucz Live tego konta, na które mają trafiać płatności. Ograniczony klucz musi pozwalać na tworzenie i odczyt Checkout Sessions oraz operacje wymagane przez cenę produktu i abonament. Odczyt rozwiniętej faktury wymaga odpowiednich uprawnień do faktur. Uprawnienia połączenia ChatGPT są odrębne od uprawnień klucza serwera.
- `STRIPE_WEBHOOK_SECRET`: sekret istniejącego punktu webhook w tym samym koncie i środowisku Live.
- `FRONTEND_URL`: `https://edu-hub.com.pl`.

W istniejącym punkcie webhook należy włączyć zdarzenia typu **snapshot**:

- `checkout.session.completed`
- `checkout.session.async_payment_succeeded`
- `invoice.paid`
- `invoice.payment_failed`
- `customer.subscription.deleted`

Adres odbiorcy: `https://edu-hub.com.pl/api/payments/stripe/webhook`. Można zachować bezpośredni adres backendu `https://lms-platform-1-dcxg.onrender.com/api/payments/stripe/webhook`, jeśli jest już skonfigurowany. Sekret musi pochodzić dokładnie z używanego punktu webhook. Zapisanie nowych zmiennych na Render wymaga wdrożenia, aby zaczęły obowiązywać.

Ujawnione sekrety należy wymienić przez panel Stripe i konfigurację Render. Nie umieszczać ich w repozytorium, logach ani wiadomościach. Zmiany kluczy nie są częścią tej poprawki kodu.

## Przebieg płatności

1. Serwer wyznacza metodę płatności w `paymentProvider` zamówienia. Abonament INF.02 otrzymuje `STRIPE`, również dla istniejącego zamówienia PENDING.
2. Checkout pobiera kwotę, walutę i e-mail z zamówienia po sprawdzeniu jego właściciela. Blokada wiersza, ponowne użycie otwartej sesji i klucz idempotencji ograniczają tworzenie podwójnych abonamentów przy ponowieniu.
3. Opłacona sesja jest pobierana ze Stripe i sprawdzana względem środowiska, numeru zamówienia, zapisanej sesji, kwoty, waluty i wariantu zakupu. Dopiero wtedy zamówienie przechodzi w PAID i aktywuje dostęp.
4. Podpisane powiadomienie webhook uruchamia ten proces także bez powrotu użytkownika na stronę. Po powrocie do ekranu zakupu aplikacja dodatkowo wykonuje uwierzytelniony `POST /api/payments/stripe/sync/{orderId}`. Ten endpoint sprawdza istniejącą sesję; nie tworzy płatności. Status jest ponawiany co 10 sekund bez nakładających się żądań.
5. Sam parametr `payment=success` w adresie nie przyznaje dostępu.
   W panelu zamówień administrator ma przycisk **Sprawdź w Stripe**, który wykonuje tę samą weryfikację istniejącej sesji i nie tworzy płatności. Zastępuje on ręczne potwierdzanie dla zamówień Stripe. Dla wcześniejszych zamówień bez sesji Stripe status pozostaje PENDING.
6. Dostęp abonamentowy kończy się zgodnie z okresem opłaconej faktury. Ponowione i starsze powiadomienia nie dodają kolejnych dni ani nie skracają dostępu. Dostęp bezterminowy jest zachowany. Nieudana płatność nie przedłuża dostępu; anulowanie abonamentu zachowuje opłacony okres.
7. Jeśli pierwsza płatność wymaga ponowienia, używany jest adres istniejącej faktury Stripe, o ile Stripe go udostępnia. Nie powstaje drugi abonament.

## Weryfikacja

Testy `StripePaymentFlowTest` obejmują cały łańcuch webhook → weryfikacja sesji → aktualizacja zamówienia → aktywacja kursu, z prawdziwą implementacją usług i zastąpionym dostępem sieciowym Stripe oraz repozytoriami. Testują także odczyt własności, płatności odrzucone/niespójne, ponowienia, odnowienia i kolejność zdarzeń.

Po wdrożeniu `/api/health` zwraca wersję `2026.12.23-stripe-inf02`. Weryfikacja techniczna nie potwierdza historycznej wpłaty ani zgodności sekretu z konkretnym punktem Live. Do odbioru produkcyjnego należy sprawdzić w Stripe dostarczenie rzeczywistego zdarzenia z odpowiedzią 2xx, PAID w panelu EduHub oraz dostęp kursanta. Nie potwierdzać ręcznie zamówienia bez dowodu płatności. Płatności wykonane wcześniej poza Stripe wymagają osobnego sprawdzenia.
