package io.casehub.work.examples;

import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

import io.casehub.platform.api.identity.GroupMember;
import io.casehub.platform.api.identity.GroupMembershipProvider;

/**
 * Maps example scenario actors to their candidate groups so that
 * {@code checkCandidateEligibility} in {@code WorkItemService.claim()}
 * resolves the claimant's groups correctly, and {@code TemplateExpander}
 * resolves {@code excludedGroups} via {@code membersOf}.
 */
@ApplicationScoped
@Alternative
@Priority(300)
public class ExampleGroupMembershipProvider implements GroupMembershipProvider {

    private static final Map<String, List<String>> ACTOR_GROUPS = Map.ofEntries(
            Map.entry("contract-reviewer", List.of("legal-team")),
            Map.entry("contract-specialist", List.of("legal-team")),
            Map.entry("moderator-dana", List.of("content-moderators")),
            Map.entry("legal-reviewer", List.of("legal-reviewer", "reviewers")),
            Map.entry("credit-analyst", List.of("credit-team")),
            Map.entry("property-surveyor", List.of("surveyor-team")),
            Map.entry("senior-underwriter", List.of("underwriting-team")),
            Map.entry("compliance-officer", List.of("compliance-team")),
            Map.entry("senior-finance-officer", List.of("finance-team")),
            Map.entry("clinic-admin", List.of("clinic-reception", "clinic-admin")),
            Map.entry("reviewer-alice", List.of("doc-reviewers", "reviewers")),
            Map.entry("reviewer-bob", List.of("doc-reviewers", "reviewers"))
                                                                               );

    private static final Map<String, Set<GroupMember>> GROUP_MEMBERS;

    static {
        Map<String, Set<GroupMember>> reverse = new java.util.HashMap<>();
        ACTOR_GROUPS.forEach((actor, groups) ->
                                     groups.forEach(group ->
                                                            reverse.computeIfAbsent(group, k -> new java.util.HashSet<>())
                                                                   .add(new GroupMember(actor, actor))));
        GROUP_MEMBERS = Map.copyOf(reverse.entrySet().stream()
                                          .collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, e -> Set.copyOf(e.getValue()))));
    }

    @Override
    public Set<GroupMember> membersOf(String groupName, String tenancyId) {
        return GROUP_MEMBERS.getOrDefault(groupName, Set.of());
    }

    @Override
    public List<String> groupsOf(String actorId, String tenancyId) {
        return ACTOR_GROUPS.getOrDefault(actorId, List.of());
    }
}
