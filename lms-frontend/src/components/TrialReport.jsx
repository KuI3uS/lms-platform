import {useEffect,useState} from "react";
import {apiFetch} from "../api/api";

export default function TrialReport({codes}){
    const [data,setData]=useState(null);
    const [cost,setCost]=useState("");
    const [message,setMessage]=useState("");
    useEffect(()=>{
        let active=true;
        apiFetch("/trials/metrics").then(report=>{
            if(!active)return;
            setData(report);
            setCost(String((report.traffic.find(row=>row.channel==="budget")?.spentCents||0)/100));
        }).catch(()=>{if(active)setMessage("Nie udało się pobrać raportu.");});
        return ()=>{active=false;};
    },[codes]);
    if(!data)return <p role="status">{message || "Pobieranie statystyk…"}</p>;
    const paid=data.rows.reduce((sum,row)=>sum+row.paid,0);
    const traffic=data.traffic.filter(row=>row.channel!=="budget");
    async function save(e){
        e.preventDefault();
        try {
            await apiFetch("/trials/spend?cents="+Math.round(Number(cost)*100),{method:"PUT"});
            setMessage("Zapisano koszt kampanii.");
        }catch(error){setMessage(error.message);}
    }
    return <section className="mb-9 space-y-4 rounded-2xl border border-white/15 bg-slate-950 p-5 text-white">
        <h2 className="text-xl font-bold">30 dni gratis · wyniki kampanii</h2>
        <p>Wizyty · {traffic.reduce((n,r)=>n+r.visits,0)} {traffic.map(r=>r.channel+" "+r.visits).join("  /  ")}</p>
        <div className="overflow-x-auto"><table className="w-full whitespace-nowrap text-left text-sm">
            <thead><tr>{["Kod / link","Rejestracje","Aktywacje","Ukończono lekcję","Abonamenty","Pierwsze wpłaty"].map(title=><th className="p-2" key={title}>{title}</th>)}</tr></thead>
            <tbody>{data.rows.map(r=><tr key={r.name} className="border-t border-white/15">
                <td className="p-2">{r.active?<a className="text-teal-300 underline" href={"/30-dni-gratis?promo="+r.name}>{r.name} ↗</a>:r.name+" · zakończony"}</td>
                {[r.registrations,r.activations,r.learners,r.paid,Number(r.revenue).toFixed(2)+" zł"].map((n,i)=><td key={i} className="p-2">{n}</td>)}
            </tr>)}</tbody>
        </table></div>
        <form onSubmit={save} className="flex flex-wrap items-center gap-3">
            <label>Łączny wydatek reklamowy (zł) <input className="w-24 rounded bg-slate-800 p-2" type="number" step="0.01" min="0" max="400" required value={cost} onChange={e=>setCost(e.target.value)}/></label>
            <button className="rounded bg-teal-700 px-4 py-2">Zapisz koszt</button>
            <span>Plan 400 zł · Pozostało {(400-Number(cost)).toFixed(2)} zł · Koszt / abonament {paid && Number(cost)>0 ? (Number(cost)/paid).toFixed(2)+" zł":"—"}</span>
        </form>
        <p role="status">{message}</p>
        <p className="text-sm leading-6 text-slate-300">Wizyty liczymy raz na źródło w sesji karty. Użyj ?utm_source=google, instagram, facebook lub tiktok. Rejestracje obejmują konta z linku, aktywacje także obecnych uczniów. Wpłaty obejmują pierwszy opłacony abonament Stripe po aktywacji na konto i kurs, ze wszystkich źródeł. Wpis kosztu nie uruchamia reklam.</p>
    </section>;
}
