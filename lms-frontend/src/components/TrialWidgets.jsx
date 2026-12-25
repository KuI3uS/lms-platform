import {useEffect, useState} from "react";
import {Link} from "react-router-dom";
import {apiFetch} from "../api/api";
import "../styles/trials.css";

export function TrialBanner() {
    const [tracks,setTracks] = useState([]);
    useEffect(() => {
        apiFetch("/trials",{skipAuthRedirect:true}).then(data =>
            setTracks([...new Set(data.map(row=>row.track))].sort())).catch(()=>{});
    },[]);
    if (!tracks.length) return null;
    return <aside className="trial-strip">
        <div><small>EGZAMIN ZAWODOWY / {tracks.join(" · ")}</small>
            <strong>30 dni nauki za 0 zł</strong>
            <span>Wybierz kurs. Bez karty i automatycznego odnowienia.</span></div>
        <Link reloadDocument className="trial-action" to="/30-dni-gratis">Wypróbuj przez 30 dni →</Link>
    </aside>;
}

export function TrialStatus() {
    const [rows,setRows] = useState([]);
    const [now,setNow] = useState(Date.now);
    useEffect(()=>{
        let active = true;
        const refresh = () => apiFetch("/trials/mine").then(data=>{if(active)setRows(data);}).catch(()=>{});
        refresh();
        const tick = setInterval(()=>setNow(Date.now()),30000);
        window.addEventListener("focus",refresh);
        return ()=>{active=false;clearInterval(tick);window.removeEventListener("focus",refresh);};
    },[]);
    return rows.map(row=>{
        const remaining = new Date(row.end).getTime()-now;
        const days = Math.ceil(remaining/86400000);
        const left = days>1 ? days+" dni" : remaining>3600000 ? Math.ceil(remaining/3600000)+" godz." : Math.max(1,Math.ceil(remaining/60000))+" min";
        return <aside className="trial-strip trial-mini" key={row.courseId}>
            <div><b>{row.track} · {remaining>0 ? "Pozostało "+left : "Okres próbny zakończony"}</b>
            <span>{remaining>0 ? "Dostęp do "+new Date(row.end).toLocaleString("pl-PL")+". Bez automatycznej opłaty." :
                "Twoje postępy są zapisane. Abonament "+Number(row.price).toFixed(2).replace(".",",")+" zł/mies."}</span></div>
            <Link className="trial-action" to={remaining>0 ? "/modules/"+row.courseId : "/checkout/"+row.courseId+"?plan=subscription"}>
                {remaining>0 ? "Kontynuuj naukę" : "Wybierz abonament"} →</Link>
        </aside>;
    });
}
