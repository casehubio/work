package io.casehub.work.rest.service;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import io.casehub.platform.api.path.Path;
import io.casehub.work.api.WorkItem;
import io.casehub.work.api.WorkItemCreateRequest;
import io.casehub.work.api.WorkItemLifecycleEvent;
import io.casehub.work.api.WorkItemPriority;
import io.casehub.work.api.WorkItemQuery;
import io.casehub.work.api.WorkItemRootView;
import io.casehub.work.api.WorkItemStatus;
import io.casehub.work.api.WorkItemSummary;
import io.casehub.work.api.spi.WorkItemApi;
import io.casehub.work.api.spi.WorkItemOperations;
import io.casehub.work.api.spi.WorkItemStore;
import io.casehub.work.api.view.WorkItemPage;
import io.casehub.work.api.view.WorkItemView;
import io.casehub.work.api.view.WorkItemWithAuditView;
import io.casehub.work.runtime.event.WorkItemEventBroadcaster;
import io.casehub.work.runtime.model.AuditEntry;
import io.casehub.work.runtime.repository.AuditEntryStore;
import io.casehub.work.runtime.service.WorkItemNotFoundException;
import io.smallrye.mutiny.Multi;

@ApplicationScoped
public class DefaultWorkItemApi implements WorkItemApi {

    @Inject
    WorkItemOperations workItemOperations;

    @Inject
    WorkItemStore workItemStore;

    @Inject
    AuditEntryStore auditEntryStore;

    @Inject
    WorkItemEventBroadcaster broadcaster;

    private io.casehub.work.runtime.service.WorkItemApiSupport delegate;

    @jakarta.annotation.PostConstruct
    void init() {
        delegate = new io.casehub.work.runtime.service.WorkItemApiSupport(workItemOperations, workItemStore);
    }

    @Override
    public WorkItemPage listAll(WorkItemStatus status, WorkItemPriority priority,
                                String label, String outcome,
                                String tenancyId, Integer offset, Integer limit) {
        return delegate.listAll(status, priority, label, outcome, tenancyId, offset, limit);
    }

    @Override
    public WorkItemWithAuditView getById(UUID workItemId, String tenancyId) {
        WorkItem wi = workItemOperations.findById(workItemId)
                                        .orElseThrow(() -> new WorkItemNotFoundException(workItemId));
        List<AuditEntry> trail = auditEntryStore.findByWorkItemId(workItemId);
        return ViewMapper.toWithAuditView(wi, trail);
    }

    @Override
    public WorkItemView create(WorkItemCreateRequest request, String tenancyId) {
        return delegate.create(request, tenancyId);
    }

    @Override
    public WorkItemView clone(UUID workItemId, String title, String createdBy, String tenancyId) {
        return delegate.clone(workItemId, title, createdBy, tenancyId);
    }

    @Override
    public WorkItemSummary inboxSummary(String assignee, List<String> candidateGroups,
                                        String candidateUser, WorkItemStatus status,
                                        WorkItemPriority priority, String type,
                                        String tenancyId) {
        return delegate.inboxSummary(assignee, candidateGroups, candidateUser, status, priority, type, tenancyId);
    }

    @Override
    public List<WorkItemRootView> inbox(String assignee, List<String> candidateGroups,
                                        String candidateUser, WorkItemStatus status,
                                        WorkItemPriority priority, String type,
                                        Boolean followUp, String outcome, String tenancyId) {
        return delegate.inbox(assignee, candidateGroups, candidateUser, status, priority, type, followUp, outcome, tenancyId);
    }

    @Override
    public WorkItemView addLabel(UUID workItemId, String path, String appliedBy, String tenancyId) {
        return delegate.addLabel(workItemId, path, appliedBy, tenancyId);
    }

    @Override
    public WorkItemView removeLabel(UUID workItemId, String path, String tenancyId) {
        return delegate.removeLabel(workItemId, path, tenancyId);
    }

    @Override
    public Multi<WorkItemLifecycleEvent> streamEvents(UUID workItemId, String type, String tenancyId) {
        return broadcaster.stream(workItemId, type, tenancyId);
    }

    @Override
    public Multi<WorkItemLifecycleEvent> streamWorkItemEvents(UUID workItemId, String tenancyId) {
        return broadcaster.stream(workItemId, null, tenancyId);
    }
}
