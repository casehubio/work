package io.casehub.work.test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Alternative;

import io.casehub.platform.api.identity.GroupMember;
import io.casehub.platform.api.identity.GroupMembershipProvider;

@ApplicationScoped
@Alternative
@Priority(200)
public class MutableGroupMembershipProvider implements GroupMembershipProvider {

    private final Map<String, Set<GroupMember>> members = new HashMap<>();

    public void addMember(String groupName, String actorId) {
        members.computeIfAbsent(groupName, k -> new HashSet<>()).add(new GroupMember(actorId, actorId));
    }

    @Override
    public Set<GroupMember> membersOf(String groupName, String tenancyId) {
        return Set.copyOf(members.getOrDefault(groupName, Set.of()));
    }

    @Override
    public List<String> groupsOf(String actorId, String tenancyId) {
        List<String> result = new ArrayList<>();
        for (Map.Entry<String, Set<GroupMember>> entry : members.entrySet()) {
            if (entry.getValue().stream().anyMatch(m -> m.actorId().equals(actorId))) {
                result.add(entry.getKey());
            }
        }
        return result;
    }

    public void reset() {
        members.clear();
    }
}
