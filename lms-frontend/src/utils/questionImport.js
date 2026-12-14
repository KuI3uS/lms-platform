export const QUESTION_IMPORT_TEMPLATE = `DZIAŁ: Sieci komputerowe

PYTANIE 1
Które urządzenie przekazuje pakiety pomiędzy różnymi sieciami IP?
A. Router
B. Hub
C. Repeater
D. Pasywny panel krosowy
POPRAWNA: A

DZIAŁ: Systemy operacyjne

PYTANIE 2
Który element systemu operacyjnego zarządza procesami i pamięcią?
A. Tapeta pulpitu
B. Jądro systemu
C. Edytor tekstu
D. Przeglądarka internetowa
POPRAWNA: B
`;

export const QUESTION_IMPORT_PROMPT = `Przygotuj 200 autorskich pytań do importu TXT w EduHub: 100 z sieci komputerowych i 100 z systemów operacyjnych. Zakres i poziom dopasuj do listy zagadnień, którą podam poniżej. Użyj poniższego formatu, bez tabel, wstępu, zakończenia ani bloków Markdown.

DZIAŁ: Sieci komputerowe

PYTANIE 1
Jednoznaczna treść pytania
A. Pierwsza odpowiedź
B. Druga odpowiedź
C. Trzecia odpowiedź
D. Czwarta odpowiedź
POPRAWNA: B

Po 100 pytaniach rozpocznij DZIAŁ: Systemy operacyjne i kontynuuj numerację do 200.
Każde pytanie ma dokładnie cztery różne odpowiedzi A–D i dokładnie jedną poprawną. Rozmieść klucz równomiernie pomiędzy A, B, C i D. Nie stosuj „wszystkie powyższe”, „A i C” ani innych zależności od kolejności odpowiedzi, bo aplikacja je tasuje. Pytania nie mogą się powtarzać ani zawierać rozwiązania w treści. Zadania obliczeniowe rozwiąż i sprawdź przed podaniem klucza. Doprecyzuj system, narzędzie i założenia, jeśli wpływają na wynik. Treść pytania maksymalnie 4000 znaków, każda odpowiedź maksymalnie 1000 znaków. Klucz POPRAWNA pozostaje w pliku administratora i nie jest pokazywany uczniowi.

ZAGADNIENIA:
[wklej tutaj zakres sprawdzianu]`;

export function downloadQuestionTemplate() {
    const url = URL.createObjectURL(new Blob([QUESTION_IMPORT_TEMPLATE], { type: "text/plain;charset=utf-8" }));
    const link = document.createElement("a");
    link.href = url;
    link.download = "EduHub-wzor-pytan-ABCD.txt";
    link.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
}
