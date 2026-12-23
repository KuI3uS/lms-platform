import { getCourseCategory } from "./courseTaxonomy.js";

export const COURSE_DIRECTIONS = [
    { id: "inf", title: "Kwalifikacje INF", description: "INF.02 · INF.03 · INF.04", detail: "Przygotuj się do egzaminu zawodowego." },
    { id: "programming", title: "Programowanie i AI", description: "Kod, aplikacje i automatyzacje", detail: "Rozwijaj umiejętności w praktycznych projektach." },
    { id: "school", title: "Przedmioty szkolne", description: "Materiał do nauki w technikum", detail: "Wróć do konkretnego przedmiotu i tematu." },
    { id: "languages", title: "Języki obce", description: "Nauka języka krok po kroku", detail: "Wybierz język i poziom dopasowany do siebie." },
    { id: "university", title: "Strefa akademicka", description: "Kursy i laboratoria dla studentów", detail: "Uporządkuj wiedzę i przećwicz materiał." },
    { id: "digital", title: "Umiejętności cyfrowe", description: "Narzędzia do codziennej pracy", detail: "Sprawniej korzystaj z technologii." }
];

export const INF_QUALIFICATIONS = {
    "INF.02": { title: "Systemy, sprzęt i sieci", description: "Administracja systemami, sieci komputerowe i obsługa sprzętu." },
    "INF.03": { title: "Strony i bazy danych", description: "Tworzenie stron, aplikacji internetowych i baz danych." },
    "INF.04": { title: "Aplikacje i testowanie", description: "Projektowanie, programowanie i testowanie aplikacji." }
};

export function getCourseQualification(course) {
    const name = `${course?.title || ""} ${course?.name || ""}`;
    const match = name.match(/(?:^|[^\p{L}\p{N}])inf[\s._-]*0?([234])(?=$|[^\p{L}\p{N}])/iu);
    return match ? `INF.0${match[1]}` : null;
}

export function getCourseDirection(course) {
    // A qualification belongs in the shared INF panel even if an older record
    // was entered as programming or digital skills.
    if (getCourseQualification(course)) return "inf";
    return {
        SCHOOL: "school", LANGUAGE: "languages", UNIVERSITY: "university",
        DIGITAL_SKILLS: "digital"
    }[getCourseCategory(course)] || "programming";
}

export function groupCoursesByDirection(courses = []) {
    const groups = COURSE_DIRECTIONS.map(direction => ({ ...direction, items: [] }));
    const byId = new Map(groups.map(group => [group.id, group]));
    for (const course of courses ?? []) byId.get(getCourseDirection(course)).items.push(course);
    // Keep source records intact, including separate content-language versions.
    byId.get("inf").items.sort((a, b) => getCourseQualification(a).localeCompare(getCourseQualification(b)));
    return groups.filter(group => group.items.length > 0);
}
