import {useEffect,useState} from "react";
import {Link,useSearchParams,useNavigate} from "react-router-dom";
import {BsHddNetwork,BsWindow,BsBraces} from "react-icons/bs";
import {useAuth} from "../context/AuthContext";
import {apiFetch} from "../api/api";
import "../styles/trials.css";

const tracks = {
    "INF.02":[BsHddNetwork,"Systemy, sprzęt i sieci","Uruchom maszynę wirtualną, skonfiguruj adres IP i sprawdź połączenie dwóch komputerów."],
    "INF.03":[BsWindow,"Strony i bazy danych","Zbuduj stronę z formularzem, zapisz dane w bazie i odczytaj je zapytaniem SQL."],
    "INF.04":[BsBraces,"Aplikacje i testowanie","Zaprojektuj klasy, zaprogramuj aplikację i przetestuj jej zachowanie dla błędnych danych."]
};
export default function TrialPage(){
    const {user,loading}=useAuth();
    const [params]=useSearchParams();
    const selected=params.get("promo")?.toUpperCase();
    const source=params.get("utm_source")?.toLowerCase() || "other";
    const [offers,setOffers]=useState(null);
    const [busy,setBusy]=useState(false);
    const [error,setError]=useState("");
    const navigate=useNavigate();
    useEffect(()=>{
        apiFetch("/trials",{skipAuthRedirect:true}).then(setOffers).catch(()=>setError("Nie udało się pobrać ofert. Odśwież stronę."));
    },[]);
    useEffect(()=>{
        if(loading || !offers?.length || user?.role==="ADMIN") return;
        const key="inf:visit:"+source.slice(0,32);
        try {
            if(sessionStorage.getItem(key)) return;
            sessionStorage.setItem(key,"1");
            apiFetch("/trials/visit?source="+encodeURIComponent(source.slice(0,32)),{method:"POST",skipAuthRedirect:true})
                .catch(()=>sessionStorage.removeItem(key));
        } catch { /* Storage is optional. */ }
    },[loading,offers,source,user]);
    async function activate(row){
        if(!user) return navigate("/register?promo="+row.name);
        setError("");setBusy(true);
        try {
            const result=await apiFetch("/access-codes/redeem",{method:"POST",body:JSON.stringify({code:row.name})});
            navigate("/modules/"+result.courseId);
        } catch(e){setError(e.message);setBusy(false);}
    }
    const items=Object.keys(tracks).map(track=>offers?.find(o=>o.track===track && o.name===selected)
        || offers?.find(o=>o.track===track)).filter(Boolean);
    return <main className="trial-page">
        <nav><Link to="/">edu<strong>hub.</strong></Link>
            <Link to={user?"/dashboard":"/login?promo="+(items.some(o=>o.name===selected)?selected:"OFERTA")}>{user?"Moja nauka":"Zaloguj się"} ↗</Link></nav>
        <header><small>EGZAMIN ZAWODOWY  /  KURSY PRAKTYCZNE</small>
            <h1>Wybierz kwalifikację.<br/><em>Ucz się 30 dni za 0 zł.</em></h1>
            <p>Bez karty. Bez automatycznego odnowienia. Po 30 dniach sam decydujesz, czy kupujesz abonament. Zachowasz swoje postępy.</p>
        </header>
        {error && <p className="trial-message" role="alert">{error}</p>}
        {!offers && !error && <p role="status">Sprawdzamy dostępność miejsc…</p>}
        {offers && (!items.length || params.has("ended") || (selected && !items.some(o=>o.name===selected))) &&
            <p className="trial-message">Wybrana promocja jest już niedostępna. <Link to="/courses">Zobacz katalog kursów →</Link></p>}
        <section className="trial-grid" aria-label="Dostępne kursy">{items.map(row=>{
            const [Icon,title,description]=tracks[row.track];
            return <article key={row.name} data-track={row.track} data-picked={row.name===selected}>
                <div><Icon aria-hidden="true"/> {row.track}</div>
                <h2>{title}</h2><p>{description}</p>
                <footer><b>{row.remaining<0?"Bez limitu miejsc":"Wolne miejsca · "+row.remaining}</b>
                <span>Aktywacja do {new Date(row.until).toLocaleString("pl-PL",{timeZone:"Europe/Warsaw"})} (PL)</span>
                <button disabled={loading||busy} className="trial-action" onClick={()=>activate(row)}>
                    {busy?"Proszę czekać…":user?"Aktywuj 30 dni za 0 zł":"Wypróbuj przez 30 dni"} →</button>
                <span>Kod <strong>{row.name}</strong> · Potem opcjonalnie {Number(row.price).toFixed(2).replace(".",",")} zł/mies.</span></footer>
            </article>;
        })}</section>
        <section className="trial-info"><h2>Jak zacząć?</h2>
            <p>Wybierz kurs i załóż konto. Potwierdź e-mail i zaloguj się przed upływem terminu. Kod zastosujemy automatycznie przy pierwszym logowaniu, o ile będą wolne miejsca.</p>
            <p>Masz już konto? Zaloguj się, wróć na tę stronę i aktywuj wybrany kurs. Okres próbny przysługuje raz na konto dla danego kursu. Termin aktywacji nie skraca Twoich 30 dni.</p>
        </section>
    </main>;
}
