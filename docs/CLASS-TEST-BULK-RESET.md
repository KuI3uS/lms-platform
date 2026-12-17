# Reset wszystkich podejść sprawdzianu

Administrator: Pytania egzaminacyjne → wybierz kurs i moduł → Podejścia uczniów
i reset po błędzie → Reset wszystkich podejść w tym sprawdzianie.

Podaj powód resetu, wpisz `RESETUJ WSZYSTKIE`, kliknij przycisk i potwierdź
aktualną liczbę podejść w oknie ostrzeżenia.

Reset obejmuje cały wybrany sprawdzian, a nie tylko pierwsze 50 pozycji listy.
Kończy trwające próby i archiwizuje dotychczasowe podejścia. Nie usuwa pytań,
odpowiedzi ani zapisanych wyników. Rejestruje administratora, powód i czas resetu.
Zdejmuje blokady pochodzące z resetowanych prób, ale nie nowszą blokadę innego
sprawdzianu. Ukrywa opublikowane omówienie, żeby umożliwić nowe podejścia.
Nie zmienia otwarcia/zamknięcia sprawdzianu i nie resetuje innych modułów.

Nowe podejście dostaje nowy czas i nowy losowany zestaw w granicach dostępnej
puli. Ujawnionych wcześniej odpowiedzi nie można cofnąć; dla kolejnej grupy
warto przygotować nową pulę. Dotychczasowe ograniczenie unikalnych zestawów
nadal obowiązuje: zbyt mała pula może wymagać powiększenia.

Operacja jest dostępna wyłącznie administratorowi. Podgląd serwera dostarcza
token powiązany z konkretnymi podejściami i modułem. Jeśli lista zmieni się
przed zatwierdzeniem, serwer odrzuca reset i wymaga ponownego potwierdzenia.
Ta sama, stara zgoda nie może objąć nowszych podejść.

Reset jest transakcyjny. Blokady są pobierane w kolejności użytkownicy
(rosnące ID) → moduł → podejścia. Końcowy odczyt pod blokadą uwzględnia aktualny
stan także przy izolacji MySQL REPEATABLE READ. Żądanie nie jest automatycznie
ponawiane po awarii sieci; przed ponowieniem należy odświeżyć listę.

Przycisk „Odśwież podejścia” ma teraz widoczny stan ładowania, godzinę ostatniej
aktualizacji oraz limit oczekiwania na odpowiedź serwera.

Weryfikacja pakietu: 82 testy backendu (w tym rzeczywista baza H2, reset 55
podejść, historia, uprawnienia, nieaktualne potwierdzenie i blokada innego
sprawdzianu), 14 testów klienta, kompilacja interfejsu i lint zmienionych modułów.
Nie wykonywano resetu na rzeczywistych podejściach uczniów.
