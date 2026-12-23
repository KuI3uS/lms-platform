import { useLocale } from "../context/LocaleContext";
import { useEffect, useMemo, useRef, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";
import { BsArrowClockwise, BsCheckCircle, BsCollection, BsExclamationTriangle, BsPlusCircle, BsSearch, BsX } from "react-icons/bs";
import { apiFetch } from "../api/api";
import { courseProgress, filterCoursesByName, isPaidCourse, sortCoursesForLearning } from "../utils/courseCatalog";
import { useAuth } from "../context/AuthContext";
import { useFeedback } from "../context/FeedbackContext";
import { CONTENT_LANGUAGES, contentLanguageLabel, courseCatalogPath, courseMatchesLanguage } from "../utils/courseContentLanguage";

import { getCourseDirection, groupCoursesByDirection } from "../utils/courseDirections";
import CourseCatalogGroups, { CourseDirectionPicker } from "../components/CourseCatalogGroups";
import WorkspacePageHeader from "../components/WorkspacePageHeader";
import "../styles/course-catalog.css";

function getErrorMessage(error) {
    try {
        const response = JSON.parse(error.message);
        return response.detail || response.message || response.error || "Wystąpił nieoczekiwany błąd.";
    } catch {
        return error.message || "Wystąpił nieoczekiwany błąd.";
    }
}

function CourseSkeleton() {
    return <div aria-hidden="true" className="overflow-hidden rounded-2xl border border-slate-200 bg-white"><div className="aspect-[16/7] animate-pulse bg-slate-200" /><div className="space-y-4 p-5"><div className="h-5 w-2/3 animate-pulse rounded bg-slate-200" /><div className="h-12 animate-pulse rounded bg-slate-100" /><div className="h-10 animate-pulse rounded-lg bg-slate-100" /></div></div>;
}

export default function CoursesPage() {
    const { user } = useAuth();
    const { language } = useLocale();
    return <CourseCatalog key={`${user?.id ?? user?.email ?? "guest"}:${user?.role ?? "unknown"}:${language}`} user={user} />;
}

function CourseCatalog({ user }) {
    const { t, language } = useLocale();
    const { confirm } = useFeedback();
    const navigate = useNavigate();
    const location = useLocation();
    const searchInput = useRef(null);
    const isAdmin = user?.role === "ADMIN";
    const [view, setView] = useState("catalog");
    const [activeSection, setActiveSection] = useState("all");
    const [direction, setDirection] = useState("all");
    const [query, setQuery] = useState("");
    const [courses, setCourses] = useState([]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState("");
    const [deletingCourseId, setDeletingCourseId] = useState(null);
    const [reload, setReload] = useState(0);
    const [contentLanguageFilter, setContentLanguageFilter] = useState("all");
    const allLanguages = isAdmin && contentLanguageFilter === "all";
    const catalogLanguage = isAdmin && !allLanguages ? contentLanguageFilter : language;

    useEffect(() => {
        let active = true;
        apiFetch(courseCatalogPath(view === "mine" ? "/courses/my" : "/courses", catalogLanguage, { allLanguages }))
            .then(data => { if (active) setCourses((data || []).filter(course => allLanguages || courseMatchesLanguage(course, catalogLanguage))); })
            .catch(loadError => { if (active) setError(getErrorMessage(loadError)); })
            .finally(() => { if (active) setLoading(false); });
        return () => { active = false; };
    }, [view, reload, catalogLanguage, allLanguages]);

    useEffect(() => {
        if (!location.state?.focusCourseSearch) return undefined;
        const frame = window.requestAnimationFrame(() => searchInput.current?.focus());
        return () => window.cancelAnimationFrame(frame);
    }, [location.key, location.state?.focusCourseSearch]);

    const changeView = nextView => {
        if (view === nextView) return;
        setLoading(true);
        setError("");
        setCourses([]);
        setView(nextView);
    };
    const refresh = () => { setLoading(true); setError(""); setReload(value => value + 1); };
    const clearSearch = () => { setQuery(""); searchInput.current?.focus(); };
    const deleteCourse = async course => {
        const title = course.title || course.name;
        if (!await confirm({ title: t("Usuń kurs"), message: t("Usunąć kurs „{value1}” wraz z całą jego zawartością?", { value1: title }), confirmLabel: t("Usuń kurs") })) return;
        try {
            setDeletingCourseId(course.id);
            setError("");
            await apiFetch(`/courses/${course.id}`, { method: "DELETE" });
            setCourses(current => current.filter(item => item.id !== course.id));
        } catch (deleteError) {
            setError(getErrorMessage(deleteError));
        } finally {
            setDeletingCourseId(null);
        }
    };

    const matchingCourses = useMemo(() => filterCoursesByName(courses.filter(course => direction === "all" || getCourseDirection(course) === direction), query), [courses, query, direction]);
    const recommended = useMemo(() => sortCoursesForLearning(matchingCourses).slice(0, 6), [matchingCourses]);
    const sections = {
        all: { label: t("Wszystkie"), description: t("Wybierz kurs lub zawęź katalog do tego, czego teraz potrzebujesz."), items: matchingCourses },
        recommended: { label: t("Polecane"), description: t("Najpierw rozpoczęte kursy i dostępne dla Ciebie programy. Do sześciu propozycji z katalogu."), items: recommended },
        paid: { label: t("Płatne"), description: t("Kursy z dostępem jednorazowym, na 30 dni lub w abonamencie — zależnie od oferty."), items: matchingCourses.filter(isPaidCourse) },
        free: { label: t("Darmowe"), description: t("Kursy, które możesz rozpocząć bez opłat."), items: matchingCourses.filter(course => !isPaidCourse(course)) },
        school: { label: t("Dla szkół"), description: t("Przedmioty szkolne i materiały dla uczniów technikum."), items: matchingCourses.filter(course => ["school", "inf"].includes(getCourseDirection(course))) }
    };
    const selected = sections[activeSection];
    const directionGroups = useMemo(() => groupCoursesByDirection(courses), [courses]);
    const groups = groupCoursesByDirection(selected.items);
    const resetFilters = () => { setDirection("all"); setActiveSection("all"); clearSearch(); };
    const totalLessons = courses.reduce((sum, course) => sum + Number(course.lessonCount || 0), 0);
    const averageProgress = courses.length ? Math.round(courses.reduce((sum, course) => sum + courseProgress(course), 0) / courses.length) : 0;

    return (
        <div className="product-page product-catalog">
            {location.state?.message && <div role="status" className="product-panel mb-5 p-4 text-sm text-teal-800"><BsCheckCircle aria-hidden="true" className="inline mr-2" />{t(location.state.message)}</div>}
            <WorkspacePageHeader eyebrow={t("Katalog EduHub")} title={view === "mine" ? t("Moje kursy") : t("Wybierz swój kierunek")}
                description={t("Egzamin zawodowy, programowanie czy przedmiot szkolny? Zacznij od tego, czego potrzebujesz.")}
                actions={isAdmin && <button type="button" onClick={() => navigate("/admin/add-course")} className="product-button product-button-primary"><BsPlusCircle aria-hidden="true" />{t("Dodaj kurs")}</button>}
            />
            <CourseDirectionPicker groups={directionGroups} selected={direction} loading={loading} onChange={setDirection} />
            <section aria-label={t("Wybierz kurs")} className="catalog-tools">
                <div className="product-catalog-language">
                    {isAdmin ? <label>{t("Język treści kursu")}<select value={contentLanguageFilter} onChange={event => { setCourses([]); setError(""); setLoading(true); setContentLanguageFilter(event.target.value); }}><option value="all">{t("Wszystkie języki")}</option>{CONTENT_LANGUAGES.map(item => <option key={item.value} value={item.value}>{t(item.label)} ({item.value.toUpperCase()})</option>)}</select></label> : <p>{t("Katalog w języku: {value1}", { value1: t(contentLanguageLabel(language)) })}</p>}
                    <details className="product-language-help"><summary>{t("Jak działają wersje językowe?")}</summary><p>{t("Każda wersja ma własne kursy, etapy i lekcje. Zmiana języka nie tłumaczy materiałów ani nie usuwa zakupów i postępu.")}</p></details>
                </div>
                <div className="product-catalog-toolbar">
                    {!isAdmin && <div className="product-view-switch" aria-label={t("Widok katalogu")}>{[{ value: "catalog", label: t("Katalog") }, { value: "mine", label: t("Moje kursy") }].map(item => <button key={item.value} type="button" aria-pressed={view === item.value} onClick={() => changeView(item.value)}>{item.label}</button>)}</div>}
                    <form role="search" aria-label={t("Wyszukiwanie kursów")} onSubmit={event => event.preventDefault()} className="product-catalog-search">
                        <label htmlFor="course-name-search" className="sr-only">{t("Szukaj kursu po nazwie")}</label><BsSearch aria-hidden="true" className="shrink-0" /><input ref={searchInput} id="course-name-search" type="search" value={query} onChange={event => setQuery(event.target.value)} onKeyDown={event => { if (event.key === "Escape") { event.preventDefault(); clearSearch(); } }} autoComplete="off" maxLength={120} placeholder={t("Szukaj kursu, np. INF.02, Java lub Python")} />{query && <button type="button" onClick={clearSearch} aria-label={t("Wyczyść wyszukiwanie kursów")}><BsX aria-hidden="true" /></button>}
                    </form>
                </div>
                <nav aria-label={t("Kategorie kursów")} className="product-catalog-filters">{Object.entries(sections).map(([key, section]) => <button key={key} type="button" aria-pressed={activeSection === key} onClick={() => setActiveSection(key)}>{section.label}<span>{loading ? "—" : section.items.length}</span></button>)}</nav>
                <div className="product-catalog-description"><p>{direction === "all" ? selected.description : t(directionGroups.find(group => group.id === direction)?.detail || selected.description)}</p><p role="status" aria-live="polite">{loading ? t("Ładowanie kursów…") : t("Liczba wyników: {value1}", { value1: selected.items.length })}</p></div>
            </section>

            {error && <div role="alert" className="product-error"><span><BsExclamationTriangle aria-hidden="true" className="inline mr-2" />{t(error)}</span><button type="button" onClick={refresh}><BsArrowClockwise aria-hidden="true" className="inline mr-2" />{t("Spróbuj ponownie")}</button></div>}
            <div id="catalog-results" aria-busy={loading}>
            {loading ? <div className="product-catalog-grid">{[0,1,2].map(item => <CourseSkeleton key={item} />)}</div> : error && courses.length === 0 ? <div className="product-empty"><h2>{t("Nie udało się pobrać katalogu")}</h2><p>{t("Spróbuj ponownie, korzystając z przycisku powyżej.")}</p></div> : selected.items.length === 0 ? <div className="product-empty">
                <BsCollection aria-hidden="true" className="mx-auto mb-4 text-2xl text-slate-400" />
                <h2>{(query.trim() || direction !== "all") ? t("Brak kursów dla wybranych filtrów") : courses.length === 0 ? view === "mine" ? t("Twoje kursy pojawią się tutaj") : t("Nie ma jeszcze kursów w tym języku") : t("W sekcji „{value1}” nie ma jeszcze kursów", { value1: selected.label })}</h2>
                {!isAdmin && !query.trim() && courses.length === 0 && <p>{t(view === "mine" ? "Zakupione kursy i postęp pozostają zapisane. Aby do nich wrócić, wybierz język, w którym kupiono kurs." : "Kursy w tej wersji pojawią się po przygotowaniu i opublikowaniu materiałów w wybranym języku. Nie pokazujemy tu kursów w innych językach.")}</p>}
                <p>{query.trim() ? t("Spróbuj krótszej nazwy albo wybierz inną kategorię. Możesz pisać bez polskich znaków.") : isAdmin ? t("Dodaj kurs, a potem uzupełnij jego etapy i lekcje.") : view === "mine" ? t("Wybierz kurs w katalogu lub aktywuj otrzymany kod dostępu.") : t("Wybierz inną sekcję lub wróć później — nowe programy pojawią się po opublikowaniu.")}</p>
                <div className="flex flex-wrap justify-center gap-3">{query.trim() && <button type="button" onClick={clearSearch} className="product-button">{t("Wyczyść wyszukiwanie")}</button>}{isAdmin && courses.length === 0 ? <button type="button" onClick={() => navigate("/admin/add-course")} className="product-button product-button-primary">{t("Dodaj pierwszy kurs")}</button> : !isAdmin && view === "mine" ? <><button type="button" onClick={() => changeView("catalog")} className="product-button product-button-primary">{t("Przejdź do katalogu")}</button><button type="button" onClick={() => navigate("/access-code")} className="product-button">{t("Mam kod dostępu")}</button></> : activeSection !== "all" && <button type="button" onClick={() => setActiveSection("all")} className="product-button">{t("Pokaż wszystkie kursy")}</button>}</div>
            </div> : <CourseCatalogGroups groups={groups} isAdmin={isAdmin} deletingCourseId={deletingCourseId} onOpen={course => navigate(course.canAccess || isAdmin ? `/modules/${course.id}` : `/checkout/${course.id}`)} onEdit={course => navigate(`/admin/courses/${course.id}/edit`)} onDelete={deleteCourse} />}
            {(!loading && (direction !== "all" || activeSection !== "all" || query.trim())) && <button type="button" className="catalog-reset product-button" onClick={resetFilters}><BsX aria-hidden="true" />{t("Wyczyść wszystkie filtry")}</button>}
            </div>
            {!loading && courses.length > 0 && <footer className="product-catalog-footer"><span>{t("Kursy")}: {courses.length}</span><span>{t("Lekcje")}: {totalLessons}</span><span>{t("Średni postęp:")} {averageProgress}%</span></footer>}
        </div>
    );
}
