package io.casehub.work.runtime.event;

import io.casehub.work.api.WorkCloudEventTypes;
import io.casehub.work.api.WorkItem;
import io.casehub.work.api.WorkItemPriority;
import io.casehub.work.runtime.model.WorkItemEntity;
import io.casehub.work.runtime.model.WorkItemTemplate;
import io.casehub.work.api.spi.WorkItemStore;
import io.casehub.work.runtime.repository.WorkItemTemplateStore;
import io.casehub.work.runtime.service.WorkItemService;
import io.cloudevents.CloudEvent;
import io.cloudevents.core.builder.CloudEventBuilder;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.enterprise.event.Event;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test verifying the full CloudEvent → WorkItem → CloudEvent round trip.
 *
 * Tests that:
 * - A REQUESTED CloudEvent creates a WorkItem via WorkCloudEventInboundAdapter
 * - The WorkItem is created with template fields applied
 * - Completing the WorkItem emits a COMPLETED CloudEvent via WorkCloudEventAdapter
 * - Duplicate CloudEvents are rejected (idempotency via callerRef)
 */
@QuarkusTest
class WorkCloudEventRoundTripTest {

    @Inject TestCloudEventCapture cloudEventCapture;
    @Inject WorkItemTemplateStore templateStore;
    @Inject WorkItemService workItemService;
    @Inject WorkItemStore workItemStore;
    @Inject Event<CloudEvent> cloudEventBus;
    @Inject EntityManager em;
    @Inject io.casehub.work.test.MutableCurrentPrincipal mutablePrincipal;
    @Inject io.casehub.work.test.MutableGroupMembershipProvider groupMembership;

    private UUID templateId;

    @BeforeEach
    @Transactional
    void setUp() {
        cloudEventCapture.clear();
        groupMembership.addMember("test-group", "test-actor");
        em.createQuery("DELETE FROM WorkItemTemplate").executeUpdate();
        em.createQuery("DELETE FROM WorkItemEntity").executeUpdate();

        final WorkItemTemplate template = new WorkItemTemplate();
        template.id                 = UUID.randomUUID();
        template.name               = "Test Template " + UUID.randomUUID();
        template.typePaths          = "[\"test-type\"]";
        template.priority           = WorkItemPriority.HIGH;
        template.candidateGroups    = "test-group";
        template.defaultExpiryHours = 48;
        template.createdBy          = "test-user";

        templateStore.put(template);
        templateId = template.id;
    }

    @Test
    void roundTrip_cloudEventToWorkItemToCloudEvent() throws InterruptedException {
        final String ceId    = UUID.randomUUID().toString();
        final String source  = "/workflows/test-approval";
        final String payload = "{\"amount\":500,\"currency\":\"USD\"}";

        final CloudEvent requestedEvent = CloudEventBuilder.v1()
                                                           .withId(ceId)
                                                           .withType(WorkCloudEventTypes.REQUESTED)
                                                           .withSource(URI.create(source))
                                                           .withDataContentType("application/json")
                                                           .withData(payload.getBytes(StandardCharsets.UTF_8))
                                                           .withExtension(WorkCloudEventTypes.EXT_TENANCY_ID, "default")
                                                           .withExtension(WorkCloudEventTypes.EXT_TEMPLATE_ID, templateId.toString())
                                                           .build();

        cloudEventBus.fireAsync(requestedEvent);

        WorkItem workItem = null;
        for (int i = 0; i < 80; i++) {
            workItem = workItemService.findByCallerRef(ceId).orElse(null);
            if (workItem != null) break;
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        assertThat(workItem).as("WorkItem should be created from CloudEvent").isNotNull();
        assertThat(workItem.callerRef()).isEqualTo(ceId);
        assertThat(workItem.payload()).isEqualTo(payload);
        assertThat(workItem.createdBy()).isEqualTo("cloudevent:" + source);
        assertThat(workItem.types()).containsExactly("test-type");
        assertThat(workItem.priority()).isEqualTo(WorkItemPriority.HIGH);
        assertThat(workItem.candidateGroups()).isEqualTo("test-group");

        workItemService.claim(workItem.id(), "test-actor");
        workItemService.start(workItem.id(), "test-actor");
        workItemService.complete(workItem.id(), "test-actor", null, null);

        List<CloudEvent> completedEvents = List.of();
        for (int i = 0; i < 80; i++) {
            completedEvents = cloudEventCapture.ofTypeAndSubject(
                    WorkCloudEventTypes.COMPLETED, workItem.id().toString());
            if (!completedEvents.isEmpty()) break;
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        assertThat(completedEvents).hasSize(1);
        final CloudEvent completedEvent = completedEvents.get(0);
        assertThat(completedEvent.getId()).isNotNull();
        assertThat(completedEvent.getType()).isEqualTo(WorkCloudEventTypes.COMPLETED);
    }

    @Test
    void idempotency_duplicateCloudEvent_doesNotCreateDuplicateWorkItem() throws InterruptedException {
        final String ceId    = UUID.randomUUID().toString();
        final String source  = "/workflows/duplicate-test";
        final String payload = "{\"test\":\"data\"}";

        final CloudEvent event = CloudEventBuilder.v1()
                                                  .withId(ceId)
                                                  .withType(WorkCloudEventTypes.REQUESTED)
                                                  .withSource(URI.create(source))
                                                  .withDataContentType("application/json")
                                                  .withData(payload.getBytes(StandardCharsets.UTF_8))
                                                  .withExtension(WorkCloudEventTypes.EXT_TENANCY_ID, "default")
                                                  .withExtension(WorkCloudEventTypes.EXT_TEMPLATE_ID, templateId.toString())
                                                  .build();

        cloudEventBus.fireAsync(event);

        for (int i = 0; i < 80; i++) {
            if (workItemService.findByCallerRef(ceId).isPresent()) break;
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        assertThat(workItemService.findByCallerRef(ceId)).isPresent();

        final long countBefore = em.createQuery("SELECT COUNT(w) FROM WorkItemEntity w", Long.class).getSingleResult();

        cloudEventBus.fireAsync(event);

        for (int i = 0; i < 40; i++) {
            try { Thread.sleep(50); } catch (InterruptedException e) { Thread.currentThread().interrupt(); break; }
        }
        final long countAfter = em.createQuery("SELECT COUNT(w) FROM WorkItemEntity w", Long.class).getSingleResult();
        assertThat(countAfter).isEqualTo(countBefore);
        assertThat(workItemService.findByCallerRef(ceId)).isPresent();
    }
}
