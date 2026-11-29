package io.casehub.work.examples;

import java.util.Set;

import jakarta.annotation.Priority;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Alternative;

import io.casehub.platform.api.identity.CurrentPrincipal;
import io.casehub.platform.api.identity.TenancyConstants;

/**
 * Permissive {@link CurrentPrincipal} for example scenarios.
 *
 * <p>Priority 300 beats {@code TenantScopedPrincipal} (150) and
 * {@code MutableCurrentPrincipal} (200).
 */
@RequestScoped
@Alternative
@Priority(300)
public class ExampleCurrentPrincipal implements CurrentPrincipal {

    @Override
    public String actorId() {
        return "example-user";
    }

    @Override
    public Set<String> groups() {
        return Set.of();
    }

    @Override
    public String tenancyId() {
        return TenancyConstants.DEFAULT_TENANT_ID;
    }

    @Override
    public boolean isCrossTenantAdmin() {
        return false;
    }
}
