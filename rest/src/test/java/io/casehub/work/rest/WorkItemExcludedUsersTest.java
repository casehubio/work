package io.casehub.work.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import io.casehub.work.test.MutableCurrentPrincipal;
import io.casehub.work.runtime.model.WorkItemTemplate;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Tests that excludedUsers is enforced at all five assignment paths. Refs #171, #186.
 */
@QuarkusTest
class WorkItemExcludedUsersTest {

    @Inject
    EntityManager em;

    @Inject
    MutableCurrentPrincipal principal;

    @Inject
    io.casehub.work.test.MutableGroupMembershipProvider groupMembership;

    @BeforeEach
    @Transactional
    void clearTemplates() {
        em.createQuery("DELETE FROM WorkItemTemplate").executeUpdate();
        groupMembership.addMember("reviewers", "test-user");
        groupMembership.addMember("ops", "test-user");
        groupMembership.addMember("ops", "alice");
        groupMembership.addMember("ops", "bob");
        groupMembership.addMember("ops", "carol");
    }

    // ── Template CRUD + snapshot ────────────────────────────────────────────

    @Test
    void createTemplate_withExcludedUsers_storesAndReturnsIt() {
        given().contentType(ContentType.JSON)
                .body("{\"name\":\"Approval\",\"candidateGroups\":\"reviewers\"," +
                      "\"excludedUsers\":\"alice,bob\",\"createdBy\":\"admin\"}")
                .post("/api/work/templates/create")
                .then()
                .statusCode(201)
                .body("excludedUsers", equalTo("alice,bob"));
    }

    @Test
    void instantiateTemplate_withExcludedUsers_snapshotsOntoWorkItem() {
        final String templateId = given().contentType(ContentType.JSON)
                .body("{\"name\":\"Exclusion Template\",\"candidateGroups\":\"reviewers\"," +
                      "\"excludedUsers\":\"alice\",\"createdBy\":\"admin\"}")
                .post("/api/work/templates/create")
                .then().statusCode(201).extract().path("id");

        given().contentType(ContentType.JSON)
                .body("{\"createdBy\":\"system\"}")
                .post("/api/work/templates/instantiate/" + templateId)
                .then()
                .statusCode(201)
                .body("excludedUsers", equalTo("alice"));
    }

    @Test
    void instantiateTemplate_withoutExcludedUsers_workItemExcludedUsersIsNull() {
        final String templateId = given().contentType(ContentType.JSON)
                .body("{\"name\":\"No Exclusion\",\"candidateGroups\":\"ops\",\"createdBy\":\"admin\"}")
                .post("/api/work/templates/create")
                .then().statusCode(201).extract().path("id");

        given().contentType(ContentType.JSON)
                .body("{\"createdBy\":\"system\"}")
                .post("/api/work/templates/instantiate/" + templateId)
                .then()
                .statusCode(201)
                .body("excludedUsers", nullValue());
    }

    // ── instantiate() assigneeId override vs template excludedUsers ──────────

    @Test
    void instantiateTemplate_withExcludedAssigneeIdOverride_returns400() {
        final String templateId = given().contentType(ContentType.JSON)
                .body("{\"name\":\"Excl Override\",\"candidateGroups\":\"reviewers\"," +
                      "\"excludedUsers\":\"alice\",\"createdBy\":\"admin\"}")
                .post("/api/work/templates/create")
                .then().statusCode(201).extract().path("id");

        given().contentType(ContentType.JSON)
                .body("{\"assigneeId\":\"alice\",\"createdBy\":\"system\"}")
                .post("/api/work/templates/instantiate/" + templateId)
                .then()
                .statusCode(400);
    }

    @Test
    void instantiateTemplate_withNonExcludedAssigneeIdOverride_returns201() {
        final String templateId = given().contentType(ContentType.JSON)
                .body("{\"name\":\"Excl Override OK\",\"candidateGroups\":\"reviewers\"," +
                      "\"excludedUsers\":\"alice\",\"createdBy\":\"admin\"}")
                .post("/api/work/templates/create")
                .then().statusCode(201).extract().path("id");

        given().contentType(ContentType.JSON)
                .body("{\"assigneeId\":\"bob\",\"createdBy\":\"system\"}")
                .post("/api/work/templates/instantiate/" + templateId)
                .then()
                .statusCode(201);
    }

    // ── Claim enforcement ──────────────────────────────────────────────────

    @Test
    void claim_byExcludedUser_returns409() {
        final String id = workItemWithExcludedUser("alice");
        principal.setActorId("alice");
        given().post("/api/work/lifecycle/claim/" + id)
                .then().statusCode(409);
    }

    @Test
    void claim_byNonExcludedUser_returns200() {
        final String id = workItemWithExcludedUser("alice");
        principal.setActorId("bob");
        given().post("/api/work/lifecycle/claim/" + id)
                .then().statusCode(200);
    }

    // ── Direct assigneeId at creation enforcement ─────────────────────────

    @Test
    void createWorkItem_withExcludedAssigneeId_returns400() {
        given().contentType(ContentType.JSON)
                .body("{\"title\":\"Conflict task\",\"candidateGroups\":\"ops\"," +
                      "\"assigneeId\":\"alice\",\"excludedUsers\":\"alice\",\"createdBy\":\"system\"}")
                .post("/api/work/items/create")
                .then()
                .statusCode(400);
    }

    @Test
    void createWorkItem_withNonExcludedAssigneeId_returns201() {
        given().contentType(ContentType.JSON)
                .body("{\"title\":\"OK task\",\"candidateGroups\":\"ops\"," +
                      "\"assigneeId\":\"bob\",\"excludedUsers\":\"alice\",\"createdBy\":\"system\"}")
                .post("/api/work/items/create")
                .then()
                .statusCode(201);
    }

    // ── Delegation enforcement ─────────────────────────────────────────────

    @Test
    void delegate_toExcludedUser_returns400() {
        final String id = workItemWithExcludedUser("alice");
        principal.setActorId("bob");
        given().post("/api/work/lifecycle/claim/" + id).then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body("{\"to\":\"alice\"}")
                .post("/api/work/lifecycle/delegate/" + id)
                .then()
                .statusCode(400);
    }

    @Test
    void delegate_toNonExcludedUser_returns200() {
        final String id = workItemWithExcludedUser("alice");
        principal.setActorId("bob");
        given().post("/api/work/lifecycle/claim/" + id).then().statusCode(200);
        given().contentType(ContentType.JSON)
                .body("{\"to\":\"carol\"}")
                .post("/api/work/lifecycle/delegate/" + id)
                .then()
                .statusCode(200);
    }

    // ── No exclusion when excludedUsers is null ────────────────────────────

    @Test
    void claim_noExclusion_whenExcludedUsersNull_returns200() {
        final String workItemId = given().contentType(ContentType.JSON)
                .body("{\"title\":\"Open task\",\"candidateGroups\":\"ops\",\"createdBy\":\"system\"}")
                .post("/api/work/items/create")
                .then().statusCode(201).extract().path("id");
        given().post("/api/work/lifecycle/claim/" + workItemId + "?claimant=alice")
                .then().statusCode(200);
    }

    // ── CREATE_DENIED audit ───────────────────────────────────────────────

    @Test
    void createWorkItem_withExcludedAssigneeId_createsDeniedAuditEntry() {
        // The WorkItem is never persisted, but the CREATE_DENIED audit entry must survive.
        // Use a distinct actor so the /audit query is unambiguous across parallel tests.
        final String actor = "denied-create-actor-" + System.nanoTime();

        given().contentType(ContentType.JSON)
                .body("{\"title\":\"Conflict task\",\"candidateGroups\":\"ops\"," +
                      "\"assigneeId\":\"alice\",\"excludedUsers\":\"alice\",\"createdBy\":\"" + actor + "\"}")
                .post("/api/work/items/create")
                .then()
                .statusCode(400);

        given().queryParam("event", "CREATE_DENIED")
                .queryParam("actorId", actor)
                .get("/api/work/audit/query")
                .then()
                .statusCode(200)
                .body("entries.size()", org.hamcrest.Matchers.greaterThan(0))
                .body("entries[0].actor", equalTo(actor))
                .body("entries[0].detail", notNullValue());
    }

    // ── Audit trail for blocked attempts ──────────────────────────────────

    @Test
    void claim_byExcludedUser_createsClaimDeniedAuditEntry() {
        final String id = workItemWithExcludedUser("alice");
        principal.setActorId("alice");
        given().post("/api/work/lifecycle/claim/" + id)
                .then().statusCode(409);

        given().get("/api/work/items/get-by-id/" + id)
                .then().statusCode(200)
                .body("auditTrail.find { it.event == 'CLAIM_DENIED' }.actor", equalTo("alice"))
                .body("auditTrail.find { it.event == 'CLAIM_DENIED' }.detail", notNullValue());
    }

    @Test
    void claim_byExcludedUser_auditEntryPersistsDespiteRejection() {
        // Verifies the blocked attempt audit entry is durably persisted and readable after a rejected claim.
        final String id = workItemWithExcludedUser("alice");
        principal.setActorId("alice");
        given().post("/api/work/lifecycle/claim/" + id).then().statusCode(409);

        // WorkItem must still be PENDING (claim was rejected)
        given().get("/api/work/items/get-by-id/" + id)
                .then().statusCode(200)
                .body("status", equalTo("PENDING"))
                .body("auditTrail.collect { it.event }.flatten()", org.hamcrest.Matchers.hasItem("CLAIM_DENIED"));
    }

    @Test
    void delegate_toExcludedUser_createsDelegateDeniedAuditEntry() {
        final String id = workItemWithExcludedUser("alice");
        principal.setActorId("bob");
        given().post("/api/work/lifecycle/claim/" + id).then().statusCode(200);

        given().contentType(ContentType.JSON)
                .body("{\"to\":\"alice\"}")
                .post("/api/work/lifecycle/delegate/" + id)
                .then().statusCode(400);

        given().get("/api/work/items/get-by-id/" + id)
                .then().statusCode(200)
                .body("auditTrail.find { it.event == 'DELEGATE_DENIED' }.actor", equalTo("bob"))
                .body("auditTrail.find { it.event == 'DELEGATE_DENIED' }.detail", org.hamcrest.Matchers.containsString("alice"));
    }

    @Test
    void claim_byAllowedUser_doesNotCreateClaimDeniedEntry() {
        final String id = workItemWithExcludedUser("alice");
        given().post("/api/work/lifecycle/claim/" + id + "?claimant=bob").then().statusCode(200);

        given().get("/api/work/items/get-by-id/" + id)
                .then().statusCode(200)
                .body("auditTrail.collect { it.event }.flatten()", org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("CLAIM_DENIED")));
    }

    // ── Helper ─────────────────────────────────────────────────────────────

    private String workItemWithExcludedUser(final String excludedUser) {
        return given().contentType(ContentType.JSON)
                .body("{\"title\":\"Exclusion test\",\"candidateGroups\":\"ops\"," +
                      "\"excludedUsers\":\"" + excludedUser + "\",\"createdBy\":\"system\"}")
                .post("/api/work/items/create")
                .then().statusCode(201).extract().path("id");
    }
}
