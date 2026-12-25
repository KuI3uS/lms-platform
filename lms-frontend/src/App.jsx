import { lazy, Suspense } from "react";
import { Link, Route, Routes, useLocation } from "react-router-dom";
import { BsLifePreserver } from "react-icons/bs";
import Layout from "./Layout";
import AdminRoute from "./components/AdminRoute";
import ProtectedRoute from "./components/ProtectedRoute";
import LocaleControls from "./components/LocaleControls.jsx";
import { useLocale } from "./context/LocaleContext.jsx";

const TrialPage = lazy(() => import("./pages/TrialPage"));
const LandingPage = lazy(() => import("./components/LandingPage"));
const JavaCourseOfferPage = lazy(() => import("./pages/JavaCourseOfferPage"));
const PythonCourseOfferPage = lazy(() => import("./pages/PythonCourseOfferPage"));
const Inf03PublicPage = lazy(() => import("./pages/Inf03PublicPage"));
const SupportPage = lazy(() => import("./pages/SupportPage"));
const Login = lazy(() => import("./Login"));
const Register = lazy(() => import("./Register"));
const ForgotPassword = lazy(() => import("./ForgotPassword"));
const ResetPassword = lazy(() => import("./ResetPassword"));
const VerifyEmail = lazy(() => import("./VerifyEmail"));
const TutoringBookingPage = lazy(() => import("./pages/TutoringBookingPage"));

const CoursesPage = lazy(() => import("./pages/CoursesPage"));
const DashboardPage = lazy(() => import("./pages/DashboardPage"));
const ModulePage = lazy(() => import("./pages/ModulePage"));
const LessonListPage = lazy(() => import("./pages/LessonListPage"));
const LessonPage = lazy(() => import("./pages/LessonPage/LessonPage.jsx"));
const TestPage = lazy(() => import("./pages/TestPage"));
const ResultsPage = lazy(() => import("./pages/ResultsPage"));
const CourseCheckoutPage = lazy(() => import("./pages/CourseCheckoutPage"));
const ExamsPage = lazy(() => import("./pages/ExamsPage"));
const ExamAttemptPage = lazy(() => import("./pages/ExamAttemptPage"));
const LearningCenterPage = lazy(() => import("./pages/LearningCenterPage"));
const LanguageReviewPage = lazy(() => import("./pages/LanguageReviewPage"));
const CertificatePage = lazy(() => import("./pages/CertificatePage"));

const AdminPage = lazy(() => import("./pages/AdminPage"));
const AdminUsers = lazy(() => import("./pages/admin/AdminUsers"));
const AddCoursePage = lazy(() => import("./pages/AddCoursePage"));
const AddQuestionPage = lazy(() => import("./pages/AddQuestionPage"));
const AdminTutoringPage = lazy(() => import("./pages/AdminTutoringPage"));
const AdminLessonPage = lazy(() => import("./pages/AdminLessonPage/AdminLessonPage.jsx"));
const AdminSubmissionsPage = lazy(() => import("./pages/AdminSubmissionsPage"));
const AdminCourseOrdersPage = lazy(() => import("./pages/AdminCourseOrdersPage"));
const AdminModulesPage = lazy(() => import("./pages/AdminModulesPage"));
const AdminQuestionsPage = lazy(() => import("./pages/AdminQuestionsPage"));
const AdminStatisticsPage = lazy(() => import("./pages/AdminStatisticsPage"));
const AdminSettingsPage = lazy(() => import("./pages/AdminSettingsPage"));
const AdminAccessCodesPage = lazy(() => import("./pages/AdminAccessCodesPage"));
const RedeemAccessCodePage = lazy(() => import("./pages/RedeemAccessCodePage"));

function PageLoader() {
    const { t } = useLocale();
    return (
        <div className="flex min-h-[45vh] items-center justify-center bg-slate-950 text-white">
            <div
                role="status"
                aria-label={t("Ładowanie strony")}
                className="h-12 w-12 animate-spin rounded-full border-4 border-cyan-500 border-t-transparent"
            />
        </div>
    );
}

export default function App() {
    const { t } = useLocale();
    const { pathname } = useLocation();
    const isAccountPage = ["/login", "/register", "/forgot-password", "/reset-password", "/verify-email"].includes(pathname);
    return (
        <Suspense fallback={<PageLoader />}>
            {isAccountPage && <div className="absolute inset-x-4 top-4 z-40 flex flex-wrap items-center justify-between gap-3"><LocaleControls compact/><Link to="/pomoc" className="inline-flex items-center gap-2 rounded-xl border border-slate-600 bg-slate-800 px-3 py-2 text-sm font-semibold text-slate-100 transition hover:bg-slate-700 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-teal-400"><BsLifePreserver aria-hidden="true" />{t("Pomoc i kontakt")}</Link></div>}
            <Routes>
                <Route path="/30-dni-gratis" element={<TrialPage />} />
                <Route path="/" element={<LandingPage />} />
                <Route path="/kurs/java-backend-developer" element={<JavaCourseOfferPage />} />
                <Route path="/kurs/python-ai-automatyzacje-dla-biznesu" element={<PythonCourseOfferPage />} />
                <Route path="/egzaminy/inf-03" element={<Inf03PublicPage />} />
                <Route path="/pomoc" element={<SupportPage />} />
                <Route path="/login" element={<Login />} />
                <Route path="/register" element={<Register />} />
                <Route path="/forgot-password" element={<ForgotPassword />} />
                <Route path="/reset-password" element={<ResetPassword />} />
                <Route path="/verify-email" element={<VerifyEmail />} />
                <Route path="/tutoring-booking" element={<TutoringBookingPage />} />
                <Route path="/certificates/:certificateNumber" element={<CertificatePage />} />

                <Route element={<ProtectedRoute />}>
                    <Route element={<Layout />}>
                        <Route path="/courses" element={<CoursesPage />} />
                        <Route path="/dashboard" element={<DashboardPage />} />
                        <Route path="/modules/:courseId" element={<ModulePage />} />
                        <Route path="/lessons/:moduleId" element={<LessonListPage />} />
                        <Route path="/lesson/:lessonId" element={<LessonPage />} />
                        <Route path="/test/:moduleId" element={<TestPage />} />
                        <Route path="/results" element={<ResultsPage />} />
                        <Route path="/checkout/:courseId" element={<CourseCheckoutPage />} />
                        <Route path="/exams" element={<ExamsPage />} />
                        <Route path="/exams/:attemptId" element={<ExamAttemptPage />} />
                        <Route path="/learning-center" element={<LearningCenterPage />} />
                        <Route path="/language-reviews" element={<LanguageReviewPage />} />
                        <Route path="/access-code" element={<RedeemAccessCodePage />} />

                        <Route path="/admin" element={<AdminRoute><AdminPage /></AdminRoute>} />
                        <Route path="/admin/users" element={<AdminRoute><AdminUsers /></AdminRoute>} />
                        <Route path="/admin/courses" element={<AdminRoute><CoursesPage /></AdminRoute>} />
                        <Route path="/admin/modules" element={<AdminRoute><AdminModulesPage /></AdminRoute>} />
                        <Route path="/admin/questions" element={<AdminRoute><AdminQuestionsPage /></AdminRoute>} />
                        <Route path="/admin/statistics" element={<AdminRoute><AdminStatisticsPage /></AdminRoute>} />
                        <Route path="/admin/settings" element={<AdminRoute><AdminSettingsPage /></AdminRoute>} />
                        <Route path="/admin/add-course" element={<AdminRoute><AddCoursePage /></AdminRoute>} />
                        <Route path="/admin/courses/:courseId/edit" element={<AdminRoute><AddCoursePage /></AdminRoute>} />
                        <Route path="/admin/add-question" element={<AdminRoute><AddQuestionPage /></AdminRoute>} />
                        <Route path="/admin/tutoring" element={<AdminRoute><AdminTutoringPage /></AdminRoute>} />
                        <Route path="/admin/lessons/:moduleId" element={<AdminRoute><AdminLessonPage /></AdminRoute>} />
                        <Route path="/admin/submissions" element={<AdminRoute><AdminSubmissionsPage /></AdminRoute>} />
                        <Route path="/admin/course-orders" element={<AdminRoute><AdminCourseOrdersPage /></AdminRoute>} />
                        <Route path="/admin/access-codes" element={<AdminRoute><AdminAccessCodesPage /></AdminRoute>} />

                        <Route path="*" element={
                            <div className="p-10 text-white">{t("404 - Strona nie istnieje")}</div>
                        } />
                    </Route>
                </Route>
            </Routes>
        </Suspense>
    );
}
