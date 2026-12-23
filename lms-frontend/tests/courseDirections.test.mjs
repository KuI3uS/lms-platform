import test from "node:test";
import assert from "node:assert/strict";
import { getCourseDirection, getCourseQualification, groupCoursesByDirection } from "../src/utils/courseDirections.js";
import { filterCoursesByName } from "../src/utils/courseCatalog.js";
import messages from "../src/i18n/catalogMessages.js";

test("INF qualifications share one group regardless of legacy category and code spelling", () => {
    const courses = [
        { id: 4, title: "INF04 — aplikacje", category: "PROGRAMMING", contentLanguage: "pl" },
        { id: 2, name: "Kurs INF.02", category: "SCHOOL" },
        { id: 3, title: "kurs INF.03 od podstaw", category: "DIGITAL_SKILLS" },
        { id: 5, name: "inf-04", category: "UNIVERSITY", contentLanguage: "en" }
    ];
    const before = structuredClone(courses);
    const groups = groupCoursesByDirection(courses);
    assert.equal(groups.length, 1);
    assert.equal(groups[0].id, "inf");
    assert.deepEqual(groups[0].items.map(course => course.id), [2, 3, 4, 5]);
    assert.deepEqual(courses, before);
    assert.equal(groups[0].items[0], courses[1]);
});

test("qualification detection rejects longer codes, word fragments and unrelated INF courses", () => {
    for (const title of ["INF.020", "INF.03a", "myINF04", "INF.08", "Informatyka", "kurs informacji 02"]) {
        assert.equal(getCourseQualification({ title }), null, title);
    }
    for (const title of ["INF02", "INF.02", "inf 02", "INF-02", "INF_02", "INF.2", "(INF.02)"]) {
        assert.equal(getCourseQualification({ title }), "INF.02", title);
    }
    assert.equal(getCourseQualification(null), null);
});

test("every source course survives grouping once with access, pricing, draft and language data intact", () => {
    const courses = [
        { id: 9, title: "Sieci komputerowe", category: "SCHOOL", published: false },
        { id: 7, title: "Java Backend Developer", billingMode: "SUBSCRIPTION", monthlyPrice: 49, canAccess: false },
        { id: 3, title: "INF.03 PL", contentLanguage: "pl", canAccess: true, progress: 25 },
        { id: 8, title: "INF.03 EN", contentLanguage: "en", accessStatus: "PENDING" },
        { id: 1, title: "Angielski", category: "LANGUAGE" },
        { id: 5, title: "Matematyka", category: "UNIVERSITY" },
        { id: 6, title: "Arkusze", category: "DIGITAL_SKILLS" },
        { id: 11, title: "Nowy kurs", category: "NEW_CATEGORY" }
    ];
    const before = structuredClone(courses);
    const result = groupCoursesByDirection(courses);
    const flattened = result.flatMap(group => group.items);
    assert.deepEqual(flattened.map(course => course.id).sort((a, b) => a - b), courses.map(course => course.id).sort((a, b) => a - b));
    for (const course of courses) assert.equal(flattened.find(item => item.id === course.id), course);
    assert.deepEqual(courses, before);
    assert.deepEqual(result.map(group => group.id), ["inf", "programming", "school", "languages", "university", "digital"]);
    assert.equal(getCourseDirection({ title: "Python + AI - automatyzacje dla biznesu" }), "programming");
});

test("empty and partial catalogs never invent a qualification or a placeholder course", () => {
    assert.deepEqual(groupCoursesByDirection([]), []);
    assert.deepEqual(groupCoursesByDirection(null), []);
    const groups = groupCoursesByDirection([{ id: 3, title: "INF.03" }]);
    assert.equal(groups[0].items.length, 1);
    assert.equal(groups[0].items[0].id, 3);
});

test("search accepts equivalent qualification spellings and still combines other name tokens", () => {
    const courses = [{ title: "Kurs INF.02 od zera" }, { title: "Kurs INF03 od zera" }, { title: "INF.04 testowanie" }];
    for (const query of ["INF02", "inf.02", "INF 02", "inf-02", "inf_02", "inf 2 zera"]) {
        assert.deepEqual(filterCoursesByName(courses, query), [courses[0]], query);
    }
    assert.deepEqual(filterCoursesByName(courses, "INF.03 zera"), [courses[1]]);
    assert.deepEqual(filterCoursesByName(courses, "INF.04 zera"), []);
});

test("new catalog messages retain all placeholders in English and Spanish", () => {
    const placeholders = value => [...value.matchAll(/\{(\w+)\}/g)].map(match => match[1]).sort();
    for (const [source, translations] of Object.entries(messages)) {
        for (const lang of ["en", "es"]) {
            assert.ok(translations[lang]?.trim(), `${source}: ${lang}`);
            assert.deepEqual(placeholders(translations[lang]), placeholders(source), `${source}: ${lang}`);
        }
    }
});
