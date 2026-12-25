package com.twojlogin.lms.service;

import com.twojlogin.lms.entity.*;
import com.twojlogin.lms.dto.AccessCodeRedemptionDto;
import com.twojlogin.lms.repository.*;
import jakarta.persistence.EntityManager;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;

@Service
@Transactional
public class TrialCampaigns {
    static final Map<String,String> ORIGINAL = Map.of(
            "1c912fa130c94df871d6fb23de508ad99b890acbc7a1560d0d65f5b002bc3bcd", "INF02",
            "653ca3d6b299ba87eda8a382f04e0a01816acffa92067c98965283891828cc20", "INF03",
            "e410e6ed06abbf38a3875230f1b6462c9d9d92122d30606bb4d6b547e606a577", "INF04");
    static final ZoneId ZONE = ZoneId.of("Europe/Warsaw");
    private final EntityManager em;
    private final CourseAccessCodeService codes;
    private final CourseAccessCodeUseRepository uses;
    private final CourseAccessService access;
    private final NotificationService notifications;

    public TrialCampaigns(EntityManager em, CourseAccessCodeService codes, CourseAccessCodeUseRepository uses,
                          CourseAccessService access, NotificationService notifications) {
        this.em = em;
        this.codes = codes;
        this.uses = uses;
        this.access = access;
        this.notifications = notifications;
    }

    static String originalHash(String alias) {
        return ORIGINAL.entrySet().stream().filter(e -> e.getValue().equals(alias)).findFirst().orElseThrow().getKey();
    }

    static String name(CourseAccessCode code) {
        if (!code.isShared() || code.getAccessType() != AccessCodeType.THIRTY_DAYS || code.getCodeHash() == null) return null;
        return ORIGINAL.getOrDefault(code.getCodeHash(), code.getPublicName());
    }

    static String qualification(Course c) {
        var match = java.util.regex.Pattern.compile("(?i)INF[. _-]?0([234])(?![0-9])").matcher(c.getName()+" "+c.getTitle());
        return match.find() ? "INF.0"+match.group(1) : "";
    }

    static boolean eligible(Course c) {
        return c.isPublished() && !qualification(c).isEmpty() && c.getBillingMode() != null
                && c.getBillingMode().allowsSubscription() && c.getMonthlyPrice() != null && c.getMonthlyPrice().signum()>0;
    }

    private List<CourseAccessCode> campaigns() {
        return em.createQuery("select c from CourseAccessCode c join fetch c.course where c.publicName is not null or c.codeHash in :hashes order by c.createdAt desc", CourseAccessCode.class)
                .setParameter("hashes", ORIGINAL.keySet()).getResultStream().filter(c -> name(c)!=null).toList();
    }

    private boolean open(CourseAccessCode c) {
        return eligible(c.getCourse()) && c.getRevokedAt()==null && !c.isExhausted()
                && c.getExpiresAt().isAfter(LocalDateTime.now(ZONE));
    }

    public CourseAccessCode available(String alias) {
        return campaigns().stream().filter(c -> name(c).equalsIgnoreCase(alias) && open(c)).findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.GONE, "Kod wygasł lub zabrakło miejsc. Wybierz inną ofertę."));
    }

    public List<?> offers() {
        return campaigns().stream().filter(this::open).map(c -> Map.of(
                "name",name(c),"track",qualification(c.getCourse()),"courseId",c.getCourse().getId(),
                "until",c.getExpiresAt().atZone(ZONE).toInstant(),"price",c.getCourse().getMonthlyPrice(),
                "remaining",c.getMaxUses()==0 ? -1 : c.getMaxUses()-c.getUsageCount())).toList();
    }

    public AccessCodeRedemptionDto start(User user) {
        if (user.getSignupTrialId()==null || uses.existsByCodeIdAndUserId(user.getSignupTrialId(),user.getId())) return null;
        var c = em.find(CourseAccessCode.class,user.getSignupTrialId(), jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (c==null || name(c)==null || !open(c)) throw new ResponseStatusException(HttpStatus.GONE, "Promocja zakończona");
        return codes.redeemHash(c.getCodeHash(),user);
    }

    public List<?> mine(User user) {
        var result = new ArrayList<>();
        for (var use : uses.findByUserId(user.getId())) {
            var c = use.getCode();
            if (name(c)==null || !eligible(c.getCourse())) continue;
            var end = use.getUsedAt().plusDays(30).atZone(ZONE).toInstant();
            if (access.hasAccess(user,c.getCourse()) != end.isAfter(Instant.now())) continue;
            result.add(Map.of("track",qualification(c.getCourse()),"courseId",c.getCourse().getId(),"end",end,
                    "price",c.getCourse().getMonthlyPrice()));
        }
        return result;
    }

    private TrialTraffic counter(String channel) {
        var row = em.find(TrialTraffic.class,channel,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        if (row==null) {
            row = new TrialTraffic();
            row.channel = channel;
            em.persist(row);
        }
        return row;
    }

    public void visit(String source) {
        counter(Set.of("google","facebook","instagram","tiktok").contains(source) ? source : "other").visits++;
    }

    public void spend(int cents) {
        if (cents<0 || cents>40000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Limit wynosi 400 zł");
        counter("budget").spentCents=cents;
    }

    public Map<String,Object> metrics() {
        var rows = new ArrayList<>();
        for (var c : campaigns()) {
            var registrations = em.createQuery("select count(u) from User u where u.signupTrialId=:id", Long.class)
                    .setParameter("id",c.getId()).getSingleResult();
            var learners = em.createQuery("""
                    select count(a) from CourseAccessCodeUse a where a.code=:code and exists
                    (select p.id from LessonProgress p where p.user=a.user and p.lesson.module.course=a.code.course
                    and p.completed=true and p.completedAt>=a.usedAt)
                    """, Long.class).setParameter("code",c).getSingleResult();
            var payments = em.createQuery("""
                    select a.user.id, o.amount from CourseAccessCodeUse a, CourseOrder o
                    where a.code=:code and a.user=o.user and a.code.course=o.course
                    and o.stripePayment=true and o.status=:paid and o.purchaseType=:plan
                    and o.amount>0 and o.currency='PLN' and o.createdAt>=a.usedAt and o.paidAt>=a.usedAt
                    order by o.paidAt, o.id
                    """, Object[].class).setParameter("code",c).setParameter("paid",CourseOrderStatus.PAID)
                    .setParameter("plan",CoursePurchaseType.SUBSCRIPTION).getResultList();
            var first = new HashMap<Long,java.math.BigDecimal>();
            for (var pair : payments) first.putIfAbsent((Long)pair[0],(java.math.BigDecimal)pair[1]);
            rows.add(Map.of("name",name(c),"track",qualification(c.getCourse()),"active",open(c),
                    "registrations",registrations,"activations",c.getUsageCount(),"learners",learners,"paid",first.size(),
                    "revenue",first.values().stream().reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add)));
        }
        return Map.of("rows",rows,"traffic",em.createQuery("from TrialTraffic",TrialTraffic.class).getResultList());
    }

    @org.springframework.scheduling.annotation.Scheduled(cron="0 15 * * * *",zone="Europe/Warsaw")
    public void reminders() {
        var now = LocalDateTime.now(ZONE);
        var recent = em.createQuery("""
                select a from CourseAccessCodeUse a join fetch a.code c join fetch a.user
                where a.usedAt between :old and :recent and (a.reminderDays is null or a.reminderDays>0)
                and (c.publicName is not null or c.codeHash in :hashes)
                """,CourseAccessCodeUse.class).setParameter("old",now.minusDays(31))
                .setParameter("recent",now.minusDays(23)).setParameter("hashes",ORIGINAL.keySet())
                .setLockMode(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE).getResultList();
        for (var use : recent) {
            var course = use.getCode().getCourse();
            var end = use.getUsedAt().plusDays(30);
            int days = !end.isAfter(now) ? 0 : !end.isAfter(now.plusDays(1)) ? 1 : !end.isAfter(now.plusDays(3)) ? 3 : 7;
            if (use.getReminderDays()!=null && days>=use.getReminderDays()) continue;
            if (!eligible(course) || access.hasAccess(use.getUser(),course)!=(days>0)) continue;
            notifications.create(use.getUser(),NotificationType.COURSE_ACCESS,
                    qualification(course)+(days==0 ? " • Koniec okresu próbnego" : " • Dostęp próbny"),
                    (days==0 ? "Dostęp wygasł. Postępy są zapisane." :
                    "Dostęp wygasa "+end.format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))+".")
                    +" Bez automatycznej opłaty.",(days==0 ? "/checkout/" : "/modules/")+course.getId());
            use.setReminderDays(days);
        }
    }
}
