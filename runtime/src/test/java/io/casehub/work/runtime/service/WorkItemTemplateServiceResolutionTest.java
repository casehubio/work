package io.casehub.work.runtime.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.casehub.work.api.WorkItemCreateRequest;
import io.casehub.work.runtime.model.AuditEntry;
import io.casehub.work.runtime.model.WorkItemEntity;
import io.casehub.work.runtime.model.WorkItemTemplate;
import io.casehub.work.runtime.repository.AuditEntryStore;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.persistence.EntityManager;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Integration tests for {@link WorkItemTemplateService#findByName} and
 * {@link WorkItemTemplateService#findByRef}. Requires a running CDI container and
 * Panache (H2 in test). Refs casehubio/engine#255.
 */
@QuarkusTest
class WorkItemTemplateServiceResolutionTest {

    @Inject
    WorkItemTemplateService templateService;

    @Inject
    AuditEntryStore auditStore;

    @Inject
    EntityManager em;

    @Inject
    io.casehub.work.test.MutableGroupMembershipProvider groupMembership;

    @BeforeEach
    @Transactional
    void clearTemplates() {
        em.createQuery("DELETE FROM WorkItemTemplate").executeUpdate();
    }

    // ── findByName ────────────────────────────────────────────────────────────

    @Test
    void findByName_uniqueMatch_returnsTemplate() {
        persist("IRB Ethics Review");

        final Optional<WorkItemTemplate> result = templateService.findByName("IRB Ethics Review");

        assertThat(result).isPresent();
        assertThat(result.get().name).isEqualTo("IRB Ethics Review");
    }

    @Test
    void findByName_noMatch_returnsEmpty() {
        final Optional<WorkItemTemplate> result = templateService.findByName("Does Not Exist");

        assertThat(result).isEmpty();
    }

    // ── findByRef ─────────────────────────────────────────────────────────────

    @Test
    void findByRef_validUuid_resolvesById() {
        final WorkItemTemplate saved = persist("Loan Approval");

        final Optional<WorkItemTemplate> result = templateService.findByRef(saved.id.toString());

        assertThat(result).isPresent();
        assertThat(result.get().id).isEqualTo(saved.id);
    }

    @Test
    void findByRef_validName_resolvesByName() {
        persist("Security Incident Triage");

        final Optional<WorkItemTemplate> result = templateService.findByRef("Security Incident Triage");

        assertThat(result).isPresent();
        assertThat(result.get().name).isEqualTo("Security Incident Triage");
    }

    @Test
    void findByRef_unknownUuid_returnsEmpty() {
        final Optional<WorkItemTemplate> result =
            templateService.findByRef(UUID.randomUUID().toString());

        assertThat(result).isEmpty();
    }

    @Test
    void findByRef_unknownName_returnsEmpty() {
        final Optional<WorkItemTemplate> result = templateService.findByRef("Unknown Template");

        assertThat(result).isEmpty();
    }

    // ── instantiate: payloadOverride ─────────────────────────────────────────

    @Test
    void instantiate_payloadOverride_deepMergedWithTemplateDefault() {
        final WorkItemTemplate t = persistWith("Clinical Trial Consent", tmpl -> {
            tmpl.defaultPayload = "{\"type\":\"default\"}";
        });

        final var request = WorkItemCreateRequest.builder()
                .templateId(t.id)
                .createdBy("casehub-engine")
                .callerRef("case:x/pi:y")
                .payload("{\"trialId\":\"T-99\"}")
                .build();
        final var workItem = templateService.createFromTemplate(request);

        assertThat(workItem).isNotNull();
        assertThat(workItem.payload()).contains("\"type\":\"default\"");
        assertThat(workItem.payload()).contains("\"trialId\":\"T-99\"");
    }

    @Test
    void instantiate_nullPayloadOverride_usesTemplateDefault() {
        final WorkItemTemplate t = persistWith("AML Check", tmpl -> {
            tmpl.defaultPayload = "{\"type\":\"aml\"}";
        });

        final var request = WorkItemCreateRequest.builder()
                .templateId(t.id)
                .createdBy("casehub-engine")
                .callerRef("case:x/pi:y")
                .build();
        final var workItem = templateService.createFromTemplate(request);

        assertThat(workItem).isNotNull();
        assertThat(workItem.payload()).isEqualTo("{\"type\":\"aml\"}");
    }

    // ── excludedGroups expansion ─────────────────────────────────────────────

    @Test
    void instantiate_excludedGroups_expandedIntoExcludedUsers() {
        groupMembership.addMember("legal-team", "alice");

        final WorkItemTemplate t = persistWith("Contract Review", tmpl -> {
            tmpl.excludedGroups = "legal-team";
        });

        final var request = WorkItemCreateRequest.builder()
                .templateId(t.id)
                .createdBy("system")
                .build();
        final io.casehub.work.api.WorkItem workItem = templateService.createFromTemplate(request);

        assertThat(workItem.excludedUsers()).contains("alice");
    }

    @Test
    void instantiate_excludedGroups_mergedWithExcludedUsers() {
        groupMembership.addMember("finance-team", "bob");

        final WorkItemTemplate t = persistWith("Budget Approval", tmpl -> {
            tmpl.excludedUsers = "carol";
            tmpl.excludedGroups = "finance-team";
        });

        final var request = WorkItemCreateRequest.builder()
                .templateId(t.id)
                .createdBy("system")
                .build();
        final io.casehub.work.api.WorkItem workItem = templateService.createFromTemplate(request);

        assertThat(workItem.excludedUsers()).contains("carol");
        assertThat(workItem.excludedUsers()).contains("bob");
    }

    @Test
    void instantiate_excludedGroups_unknownGroupProducesNullExcludedUsers() {
        final WorkItemTemplate t = persistWith("Unopened Task", tmpl -> {
            tmpl.excludedGroups = "unknown-group";
            tmpl.excludedUsers = null;
        });

        final var request = WorkItemCreateRequest.builder()
                .templateId(t.id)
                .createdBy("system")
                .build();
        final io.casehub.work.api.WorkItem workItem = templateService.createFromTemplate(request);

        assertThat(workItem.excludedUsers()).isNull();
    }

    @Test
    void createFromTemplate_excludedGroups_producesAuditDetail() {
        groupMembership.addMember("audit-test-group", "user-x");
        groupMembership.addMember("audit-test-group", "user-y");

        final WorkItemTemplate t = persistWith("Audit Test Template", tmpl -> {
            tmpl.excludedGroups = "audit-test-group";
        });

        final var request = WorkItemCreateRequest.builder()
                .templateId(t.id)
                .createdBy("system")
                .build();
        final io.casehub.work.api.WorkItem workItem = templateService.createFromTemplate(request);

        assertThat(workItem.excludedUsers()).contains("user-x");
        assertThat(workItem.excludedUsers()).contains("user-y");

        // Verify audit entry contains expansion detail
        final java.util.List<AuditEntry> auditEntries = auditStore.findByWorkItemId(workItem.id());
        assertThat(auditEntries).hasSizeGreaterThanOrEqualTo(1);
        final AuditEntry createdEvent = auditEntries.stream()
                .filter(e -> e.event.equals("CREATED"))
                .findFirst()
                .orElseThrow();
        assertThat(createdEvent.detail).contains("excludedGroups");
        assertThat(createdEvent.detail).contains("audit-test-group");
        assertThat(createdEvent.detail).contains("resolved to");
        assertThat(createdEvent.detail).contains("actor(s)");
    }

    // ── Helper ────────────────────────────────────────────────────────────────

    @Transactional
    WorkItemTemplate persist(final String name) {
        final WorkItemTemplate t = new WorkItemTemplate();
        t.name = name;
        t.createdBy = "test";
        t.tenancyId = io.casehub.platform.api.identity.TenancyConstants.DEFAULT_TENANT_ID;
        em.persist(t);
        return t;
    }

    @Transactional
    WorkItemTemplate persistWith(final String name, final Consumer<WorkItemTemplate> customizer) {
        final WorkItemTemplate t = new WorkItemTemplate();
        t.name = name;
        t.createdBy = "test";
        t.tenancyId = io.casehub.platform.api.identity.TenancyConstants.DEFAULT_TENANT_ID;
        customizer.accept(t);
        em.persist(t);
        return t;
    }
}
