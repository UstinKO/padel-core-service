package com.padle.core.application.identity;

import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrganizerProfiles {
    public static final class Missing extends RuntimeException {
        public Missing(String message) { super(message); }
    }

    public static final class Denied extends RuntimeException {
        public Denied(String message) { super(message); }
    }

    private final OwnerAccounts owners;

    public OwnerAccount view(Long id, Long actorId, boolean superAdmin, boolean organizer) {
        return permittedProfile(id, actorId, superAdmin, organizer, "No tienes permiso para ver este perfil");
    }

    @Transactional
    public OwnerAccount update(Long id, Long actorId, boolean superAdmin, boolean organizer, OwnerAccounts.Profile fields) {
        var owner = permittedProfile(id, actorId, superAdmin, organizer, "No tienes permiso para editar este perfil");
        var update = new OwnerAccounts.Profile(fields.firstName(), fields.lastName(), fields.phone(),
                superAdmin ? fields.isActive() : owner.isActive());
        return owners.updateProfile(id, update);
    }

    public List<OwnerAccount> settings(Long actorId, boolean superAdmin) {
        return superAdmin ? owners.findAll() : List.of(organization(actorId));
    }

    @Transactional
    public OwnerAccount updateOrganization(Long id, Long actorId, boolean superAdmin, String name) {
        if (!superAdmin && !actorId.equals(id)) throw new Denied("ORGANIZATION_ACCESS_DENIED");
        organization(id);
        return owners.updateOrganizationName(id, name);
    }

    private OwnerAccount organization(Long id) {
        return owners.findById(id).orElseThrow(() -> new Missing("ORGANIZER_NOT_FOUND"));
    }

    private OwnerAccount permittedProfile(Long id, Long actorId, boolean superAdmin, boolean organizer, String denial) {
        var owner = owners.findById(id).orElseThrow(() -> new Missing("Owner not found with id: " + id));
        if (!superAdmin && !(organizer && actorId.equals(owner.id()))) throw new Denied(denial);
        return owner;
    }
}
