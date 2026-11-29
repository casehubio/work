package io.casehub.work.rest.test;

import io.quarkus.arc.Arc;
import io.quarkus.test.junit.callback.QuarkusTestBeforeEachCallback;
import io.quarkus.test.junit.callback.QuarkusTestMethodContext;
import io.casehub.work.test.MutableCurrentPrincipal;

public class MutablePrincipalResetCallback implements QuarkusTestBeforeEachCallback {

    @Override
    public void beforeEach(QuarkusTestMethodContext context) {
        var container = Arc.container();
        if (container != null) {
            var handle = container.instance(MutableCurrentPrincipal.class);
            if (handle.isAvailable()) {
                handle.get().reset();
            }
            var groupHandle = container.instance(io.casehub.work.test.MutableGroupMembershipProvider.class);
            if (groupHandle.isAvailable()) {
                groupHandle.get().reset();
            }
        }
    }
}
