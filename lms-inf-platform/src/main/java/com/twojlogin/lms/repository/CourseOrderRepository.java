package com.twojlogin.lms.repository;

import com.twojlogin.lms.entity.CourseOrder;
import com.twojlogin.lms.entity.CourseOrderStatus;
import com.twojlogin.lms.entity.CoursePurchaseType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface CourseOrderRepository extends JpaRepository<CourseOrder, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CourseOrder o where o.id = :id")
    Optional<CourseOrder> findByIdForUpdate(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CourseOrder o where o.reference = :reference")
    Optional<CourseOrder> findByReferenceForUpdate(@Param("reference") String reference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from CourseOrder o where o.stripeSubscriptionId = :subscriptionId order by o.createdAt desc")
    List<CourseOrder> findByStripeSubscriptionIdForUpdate(@Param("subscriptionId") String subscriptionId);

    Optional<CourseOrder> findFirstByUserIdAndCourseIdAndStatusOrderByCreatedAtDesc(
            Long userId,
            Long courseId,
            CourseOrderStatus status
    );

    Optional<CourseOrder> findFirstByUserIdAndCourseIdAndStatusAndPurchaseTypeOrderByCreatedAtDesc(
            Long userId,
            Long courseId,
            CourseOrderStatus status,
            CoursePurchaseType purchaseType
    );

    List<CourseOrder> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<CourseOrder> findAllByOrderByCreatedAtDesc();

    Optional<CourseOrder> findByReference(String reference);

    Optional<CourseOrder> findFirstByStripeSubscriptionIdOrderByCreatedAtDesc(String subscriptionId);

    @Query("""
            select distinct courseOrder.course.id
            from CourseOrder courseOrder
            where courseOrder.user.id = :userId
              and courseOrder.status = com.twojlogin.lms.entity.CourseOrderStatus.PENDING
            """)
    List<Long> findPendingCourseIdsByUserId(@Param("userId") Long userId);

    void deleteByUserId(Long userId);

    void deleteByCourseId(Long courseId);

    @Modifying
    @Query("update CourseOrder order set order.confirmedBy = null where order.confirmedBy.id = :userId")
    void clearConfirmedBy(@Param("userId") Long userId);
}
