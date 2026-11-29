package io.casehub.work.spring;

import io.casehub.work.api.spi.WorkItemApi;
import io.casehub.work.api.spi.WorkItemOperations;
import io.casehub.work.api.spi.WorkItemStore;
import io.casehub.work.runtime.service.WorkItemApiSupport;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;

@AutoConfiguration
public class WorkItemApiAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean({WorkItemOperations.class, WorkItemStore.class})
    public WorkItemApi workItemApi(WorkItemOperations operations, WorkItemStore store) {
        return new WorkItemApiSupport(operations, store);
    }
}
