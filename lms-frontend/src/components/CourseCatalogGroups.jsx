import { Link } from "react-router-dom";
import { BsArrowRight, BsAward, BsBook, BsBraces, BsChatSquareText, BsCheckCircle, BsGrid, BsHddNetwork, BsHourglassSplit, BsLaptop, BsLockFill, BsMortarboard, BsPencil, BsTrash, BsWindowDesktop } from "react-icons/bs";
import { useLocale } from "../context/LocaleContext";
import { getCourseDescription, isJavaBackendCourse, JAVA_COURSE_PATH } from "../utils/javaCourseOffer";
import { isPythonAutomationCourse, PYTHON_COURSE_PATH } from "../utils/pythonCourseOffer";
import { getCourseCover, getGeneratedCourseCover } from "../utils/courseCover";
import { courseBillingLabel, courseProgress, isPaidCourse } from "../utils/courseCatalog";
import { contentLanguageLabel, contentLanguageOf } from "../utils/courseContentLanguage";
import { getCourseLanguageLabel, getCourseLevelLabel } from "../utils/courseTaxonomy";
import { COURSE_DIRECTIONS, getCourseQualification, INF_QUALIFICATIONS } from "../utils/courseDirections";

const directionIcons = { inf: BsAward, programming: BsBraces, school: BsBook, languages: BsChatSquareText, university: BsMortarboard, digital: BsLaptop };
const qualificationIcons = { "INF.02": BsHddNetwork, "INF.03": BsWindowDesktop, "INF.04": BsBraces };

export function CourseDirectionPicker({ groups, selected, loading, onChange }) {
    const { t } = useLocale();
    const available = new Map(groups.map(group => [group.id, group.items.length]));
    const directions = COURSE_DIRECTIONS.filter(direction => available.has(direction.id) || (loading && ["inf", "programming", "school"].includes(direction.id)));
    if (!directions.length) return null;
    return <section className="catalog-directions" aria-label={t("Wybierz kierunek nauki")}>
        <div className="catalog-directions-heading"><p>{t("Od czego zaczynamy?")}</p><button type="button" aria-pressed={selected === "all"} aria-controls="catalog-results" onClick={() => onChange("all")}><BsGrid aria-hidden="true" />{t("Wszystkie kierunki")}</button></div>
        <div className="catalog-direction-grid">{directions.map(direction => {
            const Icon = directionIcons[direction.id];
            return <button key={direction.id} type="button" className={`catalog-direction-choice catalog-tone-${direction.id}`} aria-pressed={selected === direction.id} aria-controls="catalog-results" onClick={() => onChange(direction.id)}>
                <span className="catalog-direction-icon"><Icon aria-hidden="true" /></span>
                <span className="catalog-direction-copy"><strong>{t(direction.title)}</strong><span>{t(direction.description)}</span></span>
                <span className="catalog-direction-count" aria-label={t("Liczba kursów: {count}", { count: available.get(direction.id) ?? 0 })}>{loading ? "—" : available.get(direction.id)}</span>
                <BsArrowRight className="catalog-direction-arrow" aria-hidden="true" />
            </button>;
        })}</div>
    </section>;
}

function CourseCard({ course, isAdmin, deleting, onDelete, onEdit, onOpen, compact = false }) {
    const { t, dateLocale } = useLocale();
    const code = getCourseQualification(course);
    const qualification = INF_QUALIFICATIONS[code];
    const Icon = qualificationIcons[code] || BsBook;
    const progress = courseProgress(course);
    const pending = course.accessStatus === "PENDING" && !course.canAccess && !isAdmin;
    const locked = !course.canAccess && !isAdmin;
    const description = getCourseDescription(course);
    const displayDescription = course.description?.trim() === description
        && !/^Opis kursu zostanie uzupełniony wkrótce\.?$/i.test(description) ? description : t(description);
    const hasDescription = description && !/^Opis kursu zostanie uzupełniony wkrótce\.?$/i.test(description);
    const actionLabel = pending ? t("Sprawdź płatność") : locked ? t("Zobacz opcje dostępu") : t("Otwórz plan kursu");
    const price = value => new Intl.NumberFormat(dateLocale, {
        style: "currency", currency: "PLN", maximumFractionDigits: Number(value || 0) % 1 === 0 ? 0 : 2
    }).format(Number(value || 0));
    const prices = [course.price, course.monthlyPrice].map(Number).filter(value => value > 0);
    const displayPrice = !isPaidCourse(course) ? t("Bezpłatnie")
        : course.billingMode === "SUBSCRIPTION" ? `${price(course.monthlyPrice)} ${t("/ mies.")}`
            : ["FLEXIBLE", "MONTHLY_OPTIONS"].includes(course.billingMode)
                ? t("od {value1}", { value1: price(prices.length ? Math.min(...prices) : 0) })
                : price(course.price);
    const name = course.title || course.name;

    return <article className={`product-catalog-card ${qualification ? `catalog-qualification catalog-qualification-${code.slice(-1)}` : compact ? "catalog-subject" : "catalog-program"}`}>
        {!qualification && !compact && <img src={getCourseCover(course)} alt="" loading="lazy" decoding="async" className="product-catalog-cover" onError={({ currentTarget }) => { currentTarget.onerror = null; currentTarget.src = getGeneratedCourseCover(course); }} />}
        <div className="product-catalog-card-body">
            <div className="product-card-meta">
                {qualification ? <span className="catalog-qualification-code"><Icon aria-hidden="true" />{code}</span> : compact ? <span className="catalog-subject-icon"><Icon aria-hidden="true" /></span> : <span className="product-card-category">{t(isPythonAutomationCourse(course) ? "Automatyzacje dla biznesu" : "Kurs praktyczny")}</span>}
                {isAdmin && <span className={`product-status ${course.published === false ? "product-status-warning" : "product-status-neutral"}`}>{course.published === false ? t("Szkic kursu") : t("Opublikowany")}</span>}
                {!isAdmin && course.canAccess && <span className="catalog-access-label"><BsCheckCircle aria-hidden="true" />{t("Masz dostęp")}</span>}
                <span className="product-card-language" title={t(contentLanguageLabel(contentLanguageOf(course)))}>{contentLanguageOf(course).toUpperCase()}</span>
            </div>
            <h3>{qualification ? t(qualification.title) : name}</h3>
            {qualification ? <><p className="catalog-qualification-description">{t(qualification.description)}</p><p className="catalog-course-original-title" title={name}>{name}</p></> : hasDescription && <p className="product-card-description">{displayDescription}</p>}
            {isJavaBackendCourse(course) && <Link reloadDocument to={`${JAVA_COURSE_PATH}?lang=${contentLanguageOf(course)}`} className="catalog-program-link">{t("Szczegółowy program")}<BsArrowRight aria-hidden="true" /></Link>}
            {isPythonAutomationCourse(course) && <Link reloadDocument to={`${PYTHON_COURSE_PATH}?lang=${contentLanguageOf(course)}`} className="catalog-program-link">{t("Poznaj kurs Python + AI")}<BsArrowRight aria-hidden="true" /></Link>}
            <div className="product-card-info"><span>{course.lessonCount ?? 0} {t("lekcji")}</span><span>{course.moduleCount ?? 0} {t("etapów")}</span>{!qualification && <span>{course.courseLanguage ? `${t(getCourseLanguageLabel(course.courseLanguage))} · ` : ""}{t(getCourseLevelLabel(course))}</span>}</div>
            {!locked && <div className="product-card-progress"><div><span>{t("Ukończono")} {course.completedLessonCount ?? 0} {t("z")} {course.lessonCount ?? 0} {t("lekcji")}</span><span>{progress}%</span></div><div className="product-progress-track" role="progressbar" aria-label={t("Postęp kursu: {name}", { name })} aria-valuemin={0} aria-valuemax={100} aria-valuenow={progress}><span style={{ width: `${progress}%` }} /></div></div>}
            <div className="product-card-bottom">
                <div className="product-card-price"><strong>{displayPrice}</strong><span>{t(courseBillingLabel(course))}</span></div>
                {pending && <p className="product-status product-status-warning mb-3">{t("Płatność oczekuje")}</p>}
                <button type="button" className={`product-button ${pending ? "" : "product-button-primary"}`} onClick={() => onOpen(course)} aria-label={`${actionLabel} — ${name}`}>{pending ? <BsHourglassSplit aria-hidden="true" /> : locked ? <BsLockFill aria-hidden="true" /> : null}{actionLabel}<BsArrowRight aria-hidden="true" /></button>
                {isAdmin && <div className="product-card-admin"><button type="button" onClick={() => onEdit(course)} aria-label={`${t("Edytuj")} — ${name}`}><BsPencil aria-hidden="true" />{t("Edytuj")}</button><button type="button" onClick={() => onDelete(course)} disabled={deleting} aria-label={`${t("Usuń")} — ${name}`}><BsTrash aria-hidden="true" />{deleting ? t("Usuwanie…") : t("Usuń")}</button></div>}
            </div>
        </div>
    </article>;
}

export default function CourseCatalogGroups({ groups, isAdmin, deletingCourseId, onDelete, onEdit, onOpen }) {
    const { t } = useLocale();
    return <div className="catalog-groups">{groups.map(group => {
        const inf = group.id === "inf";
        const Icon = directionIcons[group.id];
        return <section key={group.id} className={`catalog-group catalog-group-${group.id}`} aria-labelledby={`catalog-heading-${group.id}`}>
            <header className="catalog-group-heading">
                <div>{inf && <p className="catalog-group-eyebrow"><BsAward aria-hidden="true" />{t("Strefa egzaminu zawodowego")}</p>}<h2 id={`catalog-heading-${group.id}`}>{inf ? t("INF.02, INF.03 i INF.04 w jednym miejscu") : <><Icon aria-hidden="true" />{t(group.title)}</>}</h2><p>{t(inf ? "Wybierz swoją kwalifikację i przejdź prosto do jej programu." : group.detail)}</p></div>
                <span className="catalog-group-count">{t("Kursy")}: {group.items.length}</span>
            </header>
            <div className={`catalog-group-courses ${inf ? "catalog-qualification-grid" : group.id === "school" ? "catalog-subject-grid" : "catalog-program-grid"}`}>{group.items.map(course => <CourseCard key={course.id} course={course} isAdmin={isAdmin} deleting={deletingCourseId === course.id} onDelete={onDelete} onEdit={onEdit} onOpen={onOpen} compact={group.id === "school"} />)}</div>
        </section>;
    })}</div>;
}
