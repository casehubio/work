package io.casehub.work.runtime.service;

import java.util.List;

import io.casehub.work.api.WorkItem;
import io.casehub.work.api.view.WorkItemLabelView;
import io.casehub.work.api.view.WorkItemView;
import io.casehub.work.runtime.model.OutcomeCodecs;

public final class WorkItemViewMapper {

    private WorkItemViewMapper() {}

    public static WorkItemView toView(WorkItem wi) {
        return new WorkItemView(
                wi.id(), wi.title(), wi.description(),
                wi.types() == null ? List.of() : List.copyOf(wi.types()),
                wi.formKey(),
                wi.status(), wi.priority(), wi.assigneeId(), wi.owner(),
                wi.candidateGroups(), wi.candidateUsers(), wi.requiredCapabilities(),
                wi.createdBy(), wi.delegationDeclineTarget(), wi.delegationChain(),
                wi.priorStatus(), wi.payload(), wi.resolution(),
                wi.claimDeadline(), wi.expiresAt(), wi.followUpDate(),
                wi.createdAt(), wi.updatedAt(), wi.assignedAt(), wi.startedAt(),
                wi.completedAt(), wi.suspendedAt(),
                wi.labels() == null ? List.of()
                        : wi.labels().stream().map(l -> new WorkItemLabelView(l.path(), l.persistence(), l.appliedBy())).toList(),
                wi.confidenceScore(), wi.callerRef(), wi.version(),
                wi.templateId(), wi.templateVersion(), wi.outcome(),
                OutcomeCodecs.decodePermittedOutcomes(wi.permittedOutcomes()),
                wi.inputDataSchema(), wi.outputDataSchema(),
                wi.excludedUsers(), wi.scope(),
                wi.candidateScores(), wi.routingExperiences(),
                wi.compensationStatus(), wi.compensatesWorkItemId());
    }
}
