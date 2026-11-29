export const TEXT_IMPORT_FILE_ACCEPT = ".txt,.md,text/plain,text/markdown";
export const MAX_TEXT_IMPORT_FILE_BYTES = 10 * 1024 * 1024;

export function isFileTransfer(transfer) {
    return Array.from(transfer?.types || []).includes("Files")
        || Array.from(transfer?.items || []).some(item => item.kind === "file")
        || Boolean(transfer?.files?.length);
}

export function isLocalTextFilePath(value) {
    const path = String(value || "").trim().replace(/^["']|["']$/g, "");
    return !/[\r\n]/.test(path)
        && /^(?:\/|[a-z]:[\\/]|file:\/\/)/i.test(path)
        && /\.(?:txt|md)$/i.test(path);
}

export async function readTextImportFiles(files) {
    const selected = Array.from(files || []);
    if (selected.length !== 1) {
        throw new Error("Wybierz jeden plik naraz.");
    }
    const file = selected[0];
    if (!/\.(txt|md)$/i.test(file.name || "")) {
        throw new Error("Wybierz plik .txt lub .md. Plik ZIP najpierw rozpakuj.");
    }
    if (file.size > MAX_TEXT_IMPORT_FILE_BYTES) {
        throw new Error("Plik jest za duży. Maksymalny rozmiar to 10 MB.");
    }
    let text;
    try {
        text = (await file.text()).replace(/^\uFEFF/, "");
    } catch {
        throw new Error("Nie udało się odczytać pliku.");
    }
    if (!text.trim()) {
        throw new Error("Plik jest pusty. Wybierz plik z treścią do importu.");
    }
    return { name: file.name, text };
}
