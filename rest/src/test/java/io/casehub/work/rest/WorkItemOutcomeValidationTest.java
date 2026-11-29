package io.casehub.work.rest;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

import io.casehub.work.test.MutableCurrentPrincipal;
import io.casehub.work.runtime.model.WorkItemEntity;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.casehub.work.runtime.model.AuditEntry;
import io.casehub.work.runtime.model.WorkItemTemplate;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;

/**
 * Tests for strict named-outcome validation in PUT /workitems/{id}/complete.
 *
 * <p>
 * When a WorkItem was instantiated from a template that declares outcomes,
 * complete() must reject any outcome not in the declared list, and must
 * require an outcome to be provided. Refs #169.
 */
@QuarkusTest
class WorkItemOutcomeValidationTest {

    @Inject
    EntityManager em;

    @Inject
    MutableCurrentPrincipal principal;

    @Inject
    io.casehub.work.test.MutableGroupMembershipProvider groupMembership;

    @BeforeEach
    @Transactional
    void clearTemplates() {
        em.createQuery("DELETE FROM AuditEntry").executeUpdate();
        em.createQuery("DELETE FROM WorkItemEntity").executeUpdate();
        em.createQuery("DELETE FROM WorkItemTemplate").executeUpdate();
        groupMembership.addMember("reviewers", "test-user");
        groupMembership.addMember("reviewers", "alice");
        groupMembership.addMember("reviewers", "bob");
        groupMembership.addMember("ops", "test-user");
    }

    /** Create a template with outcomes, instantiate, claim, start — returns the workItem id. */
    private String workItemReadyToComplete(final String... outcomeNames) {
        // Build outcomes JSON
        final var outcomes = new StringBuilder("[");
        for (int i = 0; i < outcomeNames.length; i++) {
            if (i > 0) outcomes.append(",");
            outcomes.append("{\"name\":\"").append(outcomeNames[i])
                    .append("\",\"displayName\":\"").append(outcomeNames[i]).append("\"}");
        }
        outcomes.append("]");

        final String templateId = given().contentType(ContentType.JSON)
                .body("{\"name\":\"Approval\",\"candidateGroups\":\"reviewers\"," +
                      "\"outcomes\":" + outcomes + ",\"createdBy\":\"admin\"}")
                .post("/api/work/templates/create")
                .then().statusCode(201).extract().path("id");

        final String workItemId = given().contentType(ContentType.JSON)
                .body("{\"createdBy\":\"system\"}")
                .post("/api/work/templates/instantiate/" + templateId)
                .then().statusCode(201).extract().path("id");

        given().post("/api/work/lifecycle/claim/" + workItemId + "?claimant=alice")
                .then().statusCode(200);
        given().post("/api/work/lifecycle/start/" + workItemId + "?actor=alice")
                .then().statusCode(200);

        return workItemId;
    }

    @Test
    void complete_withValidOutcome_returns200_andSetsOutcome() {
        final String id = workItemReadyToComplete("approved", "rejected");

        given().contentType(ContentType.JSON)
                .body("{\"outcome\":\"approved\"}")
                .post("/api/work/lifecycle/complete/" + id + "?actor=alice")
                .then()
                .statusCode(200)
                .body("outcome", equalTo("approved"))
                .body("status", equalTo("COMPLETED"));
    }

    @Test
    void complete_withInvalidOutcome_returns400() {
        final String id = workItemReadyToComplete("approved", "rejected");

        given().contentType(ContentType.JSON)
                .body("{\"outcome\":\"deferred\"}")
                .post("/api/work/lifecycle/complete/" + id + "?actor=alice")
                .then()
                .statusCode(400);
    }

    @Test
    void complete_withNoOutcome_whenPermittedDeclared_returns400() {
        final String id = workItemReadyToComplete("approved", "rejected");

        given().contentType(ContentType.JSON)
                .body("{}")
                .post("/api/work/lifecycle/complete/" + id + "?actor=alice")
                .then()
                .statusCode(400);
    }

    @Test
    void complete_withOutcome_whenNoPermittedDeclared_returns200() {
        // WorkItem created directly (not from template) — no permittedOutcomes constraint
        final String workItemId = given().contentType(ContentType.JSON)
                .body("{\"title\":\"Ad hoc task\",\"candidateGroups\":\"ops\",\"createdBy\":\"system\"}")
                .post("/api/work/items/create")
                .then().statusCode(201).extract().path("id");

        given().post("/api/work/lifecycle/claim/" + workItemId + "?claimant=alice")
                .then().statusCode(200);
        given().post("/api/work/lifecycle/start/" + workItemId + "?actor=alice")
                .then().statusCode(200);

        given().contentType(ContentType.JSON)
                .body("{\"outcome\":\"any-value-accepted\"}")
                .post("/api/work/lifecycle/complete/" + workItemId + "?actor=alice")
                .then()
                .statusCode(200)
                .body("outcome", equalTo("any-value-accepted"));
    }

    // ── Conditional outcomes (#177) ──────────────────────────────────────────

    @Test
    void complete_withConditionSatisfied_returns200() {
        // Condition checks actorId — actor "alice" matches "alice"
        final String templateId = given().contentType(ContentType.JSON)
                .body("""
                        {"name":"Conditional Template","candidateGroups":"reviewers",
                         "outcomes":[{"name":"approved","displayName":"Approved","condition":"actorId == 'alice'"}],
                         "createdBy":"admin"}
                        """)
                .post("/api/work/templates/create")
                .then().statusCode(201).extract().path("id");

        final String id = given().contentType(ContentType.JSON)
                .body("{\"createdBy\":\"system\"}")
                .post("/api/work/templates/instantiate/" + templateId)
                .then().statusCode(201).extract().path("id");

        principal.setActorId("alice");
        given().post("/api/work/lifecycle/claim/" + id).then().statusCode(200);
        given().post("/api/work/lifecycle/start/" + id).then().statusCode(200);

        given().contentType(ContentType.JSON)
                .body("{\"outcome\":\"approved\"}")
                .post("/api/work/lifecycle/complete/" + id)
                .then()
                .statusCode(200)
                .body("outcome", org.hamcrest.Matchers.equalTo("approved"));
    }

    @Test
    void complete_withConditionNotSatisfied_returns400() {
        // Condition checks actorId — actor "bob" does NOT match "alice"
        final String templateId = given().contentType(ContentType.JSON)
                .body("""
                        {"name":"Conditional Template 2","candidateGroups":"reviewers",
                         "outcomes":[{"name":"approved","displayName":"Approved","condition":"actorId == 'alice'"}],
                         "createdBy":"admin"}
                        """)
                .post("/api/work/templates/create")
                .then().statusCode(201).extract().path("id");

        final String id = given().contentType(ContentType.JSON)
                .body("{\"createdBy\":\"system\"}")
                .post("/api/work/templates/instantiate/" + templateId)
                .then().statusCode(201).extract().path("id");

        given().post("/api/work/lifecycle/claim/" + id + "?claimant=bob").then().statusCode(200);
        given().post("/api/work/lifecycle/start/" + id + "?actor=bob").then().statusCode(200);

        given().contentType(ContentType.JSON)
                .body("{\"outcome\":\"approved\"}")
                .post("/api/work/lifecycle/complete/" + id + "?actor=bob")
                .then()
                .statusCode(400);
    }

    @Test
    void complete_withNoCondition_stillValidatedByName_returns400() {
        // Outcome without condition — name validation still enforced
        final String id = workItemReadyToComplete("approved", "rejected");

        given().contentType(ContentType.JSON)
                .body("{\"outcome\":\"not-in-list\"}")
                .post("/api/work/lifecycle/complete/" + id + "?actor=alice")
                .then()
                .statusCode(400);
    }

    @Test
    void complete_withNoOutcome_whenNoPermittedDeclared_returns200() {
        // Existing behaviour preserved — no outcome required when template has no outcomes
        final String workItemId = given().contentType(ContentType.JSON)
                .body("{\"title\":\"Legacy task\",\"candidateGroups\":\"ops\",\"createdBy\":\"system\"}")
                .post("/api/work/items/create")
                .then().statusCode(201).extract().path("id");

        given().post("/api/work/lifecycle/claim/" + workItemId + "?claimant=alice")
                .then().statusCode(200);
        given().post("/api/work/lifecycle/start/" + workItemId + "?actor=alice")
                .then().statusCode(200);

        given().contentType(ContentType.JSON)
                .body("{\"resolution\":\"done\"}")
                .post("/api/work/lifecycle/complete/" + workItemId + "?actor=alice")
                .then()
                .statusCode(200)
                .body("outcome", equalTo(null));
    }
}
