package io.casehub.work.runtime.multiinstance;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import org.awaitility.Awaitility;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.casehub.platform.api.identity.TenancyConstants;
import io.casehub.work.api.WorkItemCreateRequest;
import io.casehub.work.runtime.model.WorkItemEntity;
import io.casehub.work.runtime.model.WorkItemSpawnGroup;
import io.casehub.work.api.WorkItemStatus;
import io.casehub.work.runtime.model.WorkItemTemplate;
import io.casehub.work.runtime.service.WorkItemService;
import io.casehub.work.runtime.service.WorkItemTemplateService;
import jakarta.persistence.EntityManager;
import io.quarkus.test.junit.QuarkusTest;

@QuarkusTest
class MultiInstanceCoordinatorTest {

    @Inject
    WorkItemTemplateService templateService;

    @Inject
    WorkItemService workItemService;

    @Inject
    MultiInstanceSpawnService spawnService;

    @Inject
    EntityManager em;

    @Inject
    io.casehub.work.test.MutableCurrentPrincipal mutablePrincipal;

    @Inject
    io.casehub.work.test.MutableGroupMembershipProvider groupMembership;

    @BeforeEach
    @Transactional
    void clearTemplates() {
        em.createQuery("DELETE FROM WorkItemTemplate").executeUpdate();
        groupMembership.addMember("testers", "alice");
        groupMembership.addMember("testers", "bob");
        groupMembership.addMember("testers", "charlie");
    }

    private UUID createGroupAndGetParentId(int instanceCount, int requiredCount) {
        return inTx(() -> {
            WorkItemTemplate t = new WorkItemTemplate();
            t.name = "CoordinatorTest";
            t.candidateGroups = "testers";
            t.createdBy = "test";
            t.instanceCount = instanceCount;
            t.requiredCount = requiredCount;
            t.tenancyId = TenancyConstants.DEFAULT_TENANT_ID;
            em.persist(t);
            final var request = WorkItemCreateRequest.builder()
                    .templateId(t.id)
                    .createdBy("test")
                    .build();
            return templateService.createFromTemplate(request).id();
        });
    }

    @Test
    void parentCompletesWhenMChildrenComplete() {
        UUID parentId = createGroupAndGetParentId(3, 2);
        List<UUID> childIds = inTx(() -> em.createQuery("FROM WorkItemEntity WHERE parentId = ?1", WorkItemEntity.class).setParameter(1, parentId).getResultList().stream().map(w -> w.id).toList());

        inTx(() -> workItemService.claim(childIds.get(0), "alice"));
        inTx(() -> workItemService.start(childIds.get(0), "alice"));
        inTx(() -> workItemService.complete(childIds.get(0), "alice", "approved", null));

        inTx(() -> workItemService.claim(childIds.get(1), "bob"));
        inTx(() -> workItemService.start(childIds.get(1), "bob"));
        inTx(() -> workItemService.complete(childIds.get(1), "bob", "approved", null));

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            WorkItemEntity parent = inTx(() -> em.find(WorkItemEntity.class, parentId));
            assertThat(parent.status).isEqualTo(WorkItemStatus.COMPLETED);
        });
    }

    @Test
    void parentRejectedWhenGroupCannotReachM() {
        UUID parentId = createGroupAndGetParentId(3, 2);
        List<UUID> childIds = inTx(() -> em.createQuery("FROM WorkItemEntity WHERE parentId = ?1", WorkItemEntity.class).setParameter(1, parentId).getResultList().stream().map(w -> w.id).toList());

        // 2 rejections — remaining(1) < needed(2), group fails
        inTx(() -> workItemService.claim(childIds.get(0), "alice"));
        inTx(() -> workItemService.start(childIds.get(0), "alice"));
        inTx(() -> workItemService.reject(childIds.get(0), "alice", "denied", null));

        inTx(() -> workItemService.claim(childIds.get(1), "bob"));
        inTx(() -> workItemService.start(childIds.get(1), "bob"));
        inTx(() -> workItemService.reject(childIds.get(1), "bob", "denied", null));

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            WorkItemEntity parent = inTx(() -> em.find(WorkItemEntity.class, parentId));
            assertThat(parent.status).isEqualTo(WorkItemStatus.REJECTED);
        });
    }

    @Test
    void cancelPolicyRemovesRemainingChildrenAfterThreshold() {
        UUID parentId = inTx(() -> {
            WorkItemTemplate t = new WorkItemTemplate();
            t.name = "CancelTest";
            t.candidateGroups = "testers";
            t.createdBy = "test";
            t.instanceCount = 5;
            t.requiredCount = 2;
            t.onThresholdReached = "CANCEL";
            t.tenancyId = TenancyConstants.DEFAULT_TENANT_ID;
            em.persist(t);
            final var request = WorkItemCreateRequest.builder()
                    .templateId(t.id).createdBy("test").build();
            return templateService.createFromTemplate(request).id();
        });

        List<UUID> childIds = inTx(() -> em.createQuery("FROM WorkItemEntity WHERE parentId = ?1", WorkItemEntity.class).setParameter(1, parentId).getResultList().stream().map(w -> w.id).toList());

        inTx(() -> workItemService.claim(childIds.get(0), "alice"));
        inTx(() -> workItemService.start(childIds.get(0), "alice"));
        inTx(() -> workItemService.complete(childIds.get(0), "alice", "approved", null));

        inTx(() -> workItemService.claim(childIds.get(1), "bob"));
        inTx(() -> workItemService.start(childIds.get(1), "bob"));
        inTx(() -> workItemService.complete(childIds.get(1), "bob", "approved", null));

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            long cancelled = inTx(() -> em.createQuery("SELECT COUNT(e) FROM WorkItemEntity e WHERE e.parentId = ?1 AND e.status = ?2", Long.class).setParameter(1, parentId).setParameter(2, WorkItemStatus.CANCELLED).getSingleResult());
            assertThat(cancelled).isEqualTo(3);
        });
    }

    @Test
    void leavePolicyDoesNotCancelRemainingChildren() {
        UUID parentId = inTx(() -> {
            WorkItemTemplate t = new WorkItemTemplate();
            t.name = "KeepTest";
            t.candidateGroups = "testers";
            t.createdBy = "test";
            t.instanceCount = 3;
            t.requiredCount = 2;
            t.onThresholdReached = "KEEP";
            t.tenancyId = TenancyConstants.DEFAULT_TENANT_ID;
            em.persist(t);
            final var request = WorkItemCreateRequest.builder()
                    .templateId(t.id).createdBy("test").build();
            return templateService.createFromTemplate(request).id();
        });

        List<UUID> childIds = inTx(() -> em.createQuery("FROM WorkItemEntity WHERE parentId = ?1", WorkItemEntity.class).setParameter(1, parentId).getResultList().stream().map(w -> w.id).toList());

        inTx(() -> workItemService.claim(childIds.get(0), "alice"));
        inTx(() -> workItemService.start(childIds.get(0), "alice"));
        inTx(() -> workItemService.complete(childIds.get(0), "alice", "approved", null));

        inTx(() -> workItemService.claim(childIds.get(1), "bob"));
        inTx(() -> workItemService.start(childIds.get(1), "bob"));
        inTx(() -> workItemService.complete(childIds.get(1), "bob", "approved", null));

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            WorkItemEntity parent = inTx(() -> em.find(WorkItemEntity.class, parentId));
            assertThat(parent.status).isEqualTo(WorkItemStatus.COMPLETED);
        });

        WorkItemEntity third = inTx(() -> em.find(WorkItemEntity.class, childIds.get(2)));
        assertThat(third.status).isEqualTo(WorkItemStatus.PENDING);
    }

    @Test
    void policyTriggeredIsIdempotent() {
        UUID parentId = createGroupAndGetParentId(3, 2);
        List<UUID> childIds = inTx(() -> em.createQuery("FROM WorkItemEntity WHERE parentId = ?1", WorkItemEntity.class).setParameter(1, parentId).getResultList().stream().map(w -> w.id).toList());

        // Complete all 3 (exceeds M=2) — parent should complete exactly once
        for (UUID childId : childIds) {
            inTx(() -> workItemService.claim(childId, "alice"));
            inTx(() -> workItemService.start(childId, "alice"));
            inTx(() -> workItemService.complete(childId, "alice", "approved", null));
        }

        Awaitility.await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
            WorkItemSpawnGroup group = inTx(() -> em.createQuery("FROM WorkItemSpawnGroup WHERE parentId = ?1 AND requiredCount IS NOT NULL", WorkItemSpawnGroup.class).setParameter(1, parentId).setMaxResults(1).getResultList().stream().findFirst().orElse(null));
            assertThat(group.policyTriggered).isTrue();
        });

        WorkItemEntity parent = inTx(() -> em.find(WorkItemEntity.class, parentId));
        assertThat(parent.status).isEqualTo(WorkItemStatus.COMPLETED);
    }

    @Test
    void createGroup_withCallerRef_setsOnParentOnly() {
        final String callerRef = "case:550e8400-e29b-41d4-a716-446655440000/pi:plan-gate";

        final UUID parentId = inTx(() -> {
            WorkItemTemplate t = new WorkItemTemplate();
            t.name = "CallerRefTest";
            t.candidateGroups = "testers";
            t.createdBy = "test";
            t.instanceCount = 3;
            t.requiredCount = 2;
            t.tenancyId = TenancyConstants.DEFAULT_TENANT_ID;
            em.persist(t);
            final WorkItemCreateRequest req = WorkItemCreateRequest.builder()
                    .title(t.name).createdBy("test").callerRef(callerRef)
                    .candidateGroups(t.candidateGroups).templateId(t.id).build();
            return spawnService.createGroup(req, t, null).id();
        });

        final WorkItemEntity parent = inTx(() -> em.find(WorkItemEntity.class, parentId));
        assertThat(parent.callerRef).isEqualTo(callerRef);

        final List<WorkItemEntity> children = inTx(() ->
            em.createQuery("FROM WorkItemEntity WHERE parentId = ?1", WorkItemEntity.class).setParameter(1, parentId).getResultList());
        assertThat(children).hasSize(3);
        assertThat(children).allSatisfy(child ->
            assertThat(child.callerRef).isNull());
    }

    @Transactional
    <T> T inTx(Supplier<T> s) {
        return s.get();
    }

    @Transactional
    void inTx(Runnable r) {
        r.run();
    }
}
