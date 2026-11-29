import { useEffect, useId, useRef, useState } from "react";
import { BsCheckCircle, BsCloudArrowUp, BsFileEarmarkText } from "react-icons/bs";
import { useLocale } from "../context/LocaleContext.jsx";
import {
    isFileTransfer,
    isLocalTextFilePath,
    readTextImportFiles,
    TEXT_IMPORT_FILE_ACCEPT
} from "../utils/textImportFile.js";

export default function TextImportField({
    value,
    onChange,
    onReadingChange,
    disabled = false,
    label,
    placeholder,
    rows = 14
}) {
    const { t } = useLocale();
    const id = useId();
    const picker = useRef(null);
    const request = useRef(0);
    const dragDepth = useRef(0);
    const mounted = useRef(true);
    const [dragging, setDragging] = useState(false);
    const [reading, setReading] = useState(false);
    const [loadedName, setLoadedName] = useState("");
    const [error, setError] = useState("");

    useEffect(() => {
        mounted.current = true;
        return () => {
            mounted.current = false;
            request.current += 1;
            onReadingChange?.(false);
        };
    }, [onReadingChange]);

    const loadFiles = async files => {
        if (disabled) return;
        const current = ++request.current;
        setError("");
        setLoadedName("");
        setReading(true);
        onReadingChange?.(true);
        try {
            const result = await readTextImportFiles(files);
            if (!mounted.current || current !== request.current) return;
            onChange(result.text);
            setLoadedName(result.name);
        } catch (cause) {
            if (mounted.current && current === request.current) {
                setError(cause.message);
            }
        } finally {
            if (mounted.current && current === request.current) {
                setReading(false);
                onReadingChange?.(false);
            }
        }
    };

    const stopFileDrag = event => {
        if (!isFileTransfer(event.dataTransfer)) return false;
        event.preventDefault();
        event.stopPropagation();
        return true;
    };
    const pathOnly = isLocalTextFilePath(value);

    return (
        <div
            role="region"
            aria-label={t("Import z pliku")}
            aria-busy={reading}
            onDragEnter={event => {
                if (!stopFileDrag(event)) return;
                dragDepth.current += 1;
                if (!disabled) setDragging(true);
            }}
            onDragOver={event => {
                if (!stopFileDrag(event)) return;
                event.dataTransfer.dropEffect = disabled ? "none" : "copy";
            }}
            onDragLeave={event => {
                if (!stopFileDrag(event)) return;
                dragDepth.current = Math.max(0, dragDepth.current - 1);
                if (dragDepth.current === 0) setDragging(false);
            }}
            onDrop={event => {
                if (!stopFileDrag(event)) return;
                dragDepth.current = 0;
                setDragging(false);
                if (!disabled) void loadFiles(event.dataTransfer.files);
            }}
            className={`relative mt-5 rounded-2xl border-2 border-dashed p-3 transition sm:p-4 ${
                dragging ? "border-cyan-300 bg-cyan-400/10 ring-4 ring-cyan-400/10" : "border-slate-600/60 bg-slate-950/30"
            }`}
        >
            <div className="flex flex-wrap items-center gap-4">
                <button
                    type="button"
                    disabled={disabled || reading}
                    onClick={() => picker.current?.click()}
                    className="inline-flex items-center gap-2 rounded-xl border border-white/15 bg-white/[0.06] px-4 py-3 text-sm font-bold text-slate-100 transition hover:bg-white/10 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-cyan-300 disabled:cursor-not-allowed disabled:opacity-40"
                >
                    <BsFileEarmarkText aria-hidden="true" />
                    {t(reading ? "Odczytywanie pliku…" : "Wybierz plik z komputera")}
                </button>
                <input
                    ref={picker}
                    type="file"
                    aria-label={t("Wybierz plik .txt lub .md")}
                    accept={TEXT_IMPORT_FILE_ACCEPT}
                    disabled={disabled || reading}
                    tabIndex={-1}
                    className="sr-only"
                    onChange={event => {
                        const files = Array.from(event.target.files || []);
                        event.target.value = "";
                        if (files.length) void loadFiles(files);
                    }}
                />
                <p id={`${id}-help`} className="text-sm leading-6 text-slate-300">
                    <strong className="block text-slate-100">{t("lub przeciągnij i upuść plik tutaj")}</strong>
                    {t("TXT lub MD, do 10 MB. Treść wczyta się automatycznie do podglądu.")}
                </p>
            </div>

            <label htmlFor={`${id}-text`} className="mt-4 block text-sm font-bold text-slate-200">
                {label || t("Treść do importu")}
            </label>
            <textarea
                id={`${id}-text`}
                value={value}
                disabled={disabled}
                rows={rows}
                placeholder={placeholder}
                aria-describedby={`${id}-help ${id}-status`}
                onChange={event => {
                    // Manual edits take precedence over an earlier asynchronous file read.
                    request.current += 1;
                    setReading(false);
                    onReadingChange?.(false);
                    setLoadedName("");
                    setError("");
                    onChange(event.target.value);
                }}
                onPaste={event => {
                    const files = Array.from(event.clipboardData.files || []);
                    if (files.length) {
                        event.preventDefault();
                        void loadFiles(files);
                    }
                }}
                className="mt-2 w-full resize-y rounded-xl border border-white/15 bg-slate-950/85 p-4 font-mono text-sm leading-6 text-slate-200 outline-none transition placeholder:text-slate-600 focus:border-cyan-300 focus:ring-2 focus:ring-cyan-300/15 disabled:opacity-60"
            />
            <div id={`${id}-status`} role="status" aria-live="polite" className="mt-2 text-sm leading-6">
                {reading && <p className="text-cyan-200">{t("Odczytywanie pliku…")}</p>}
                {!reading && loadedName && <p className="flex items-start gap-2 text-emerald-200">
                    <BsCheckCircle aria-hidden="true" className="mt-1 shrink-0" />
                    <span className="min-w-0 break-words">{t("Wczytano plik: {value0}", { value0: loadedName })}</span>
                </p>}
                {(error || pathOnly) && <p className="text-amber-200">
                    {t(error || "To jest ścieżka do pliku. Przeciągnij sam plik z Findera lub Eksploratora albo użyj przycisku wyboru pliku.")}
                    {error && value.trim() && <> {t("Treść w polu nie została zmieniona.")}</>}
                </p>}
            </div>
            {dragging && <div className="pointer-events-none absolute inset-0 grid place-items-center rounded-2xl border-2 border-cyan-300 bg-slate-950/95 p-6 text-center">
                <div>
                    <BsCloudArrowUp aria-hidden="true" className="mx-auto mb-3 text-4xl text-cyan-300" />
                    <p className="text-xl font-black text-white">{t("Upuść plik, aby wczytać jego treść")}</p>
                    <p className="mt-2 text-sm text-cyan-100">{t("Podgląd pojawi się automatycznie. Zapis zatwierdzisz przyciskiem importu.")}</p>
                </div>
            </div>}
        </div>
    );
}
