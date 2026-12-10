package fr.inrae.fishola.database;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2025 INRAE - UMR CARRTEL
 * %%
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 * #L%
 */

import at.favre.lib.crypto.bcrypt.BCrypt;
import fr.inrae.fishola.entities.tables.daos.FisholaAdminDao;
import fr.inrae.fishola.entities.tables.daos.FisholaAdminDepartmentsDao;
import fr.inrae.fishola.entities.tables.pojos.FisholaAdmin;
import fr.inrae.fishola.entities.tables.pojos.FisholaAdminDepartments;
import fr.inrae.fishola.entities.tables.records.FisholaAdminRecord;
import fr.inrae.fishola.rest.security.AdminProfileForAdmin;
import fr.inrae.fishola.rest.security.ImmutableAdminProfileForAdmin;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.jboss.logging.Logger;
import org.jooq.DSLContext;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static fr.inrae.fishola.entities.Tables.FISHOLA_ADMIN;
import static fr.inrae.fishola.entities.Tables.FISHOLA_ADMIN_DEPARTMENTS;
import static fr.inrae.fishola.entities.Tables.WATER_ENTITY_DEPARTMENT;

@Singleton
public class AdminDao extends AbstractCarnetDao {

    @Inject
    protected Logger log;

    public String hashPassword(String password) {
        int cost = config.passwordHashCost();
        String result = BCrypt.withDefaults().hashToString(cost, password.toCharArray());
        return result;
    }

    protected boolean verifyPassword(String plain, String hashed) {
        // Authentification nominative uniquement (#55) : on vérifie le hash bcrypt propre
        // au compte, pour tous les rôles. Le repli « mot de passe national partagé »
        // (application.properties) a été retiré : plus aucune imputabilité partagée.
        return verifyBcrypt(plain, hashed);
    }

    private boolean verifyBcrypt(String plain, String hashed) {
        if (plain == null || hashed == null || hashed.isBlank()) {
            return false;
        }
        try {
            return BCrypt.verifyer().verify(plain.toCharArray(), hashed).verified;
        } catch (Exception eee) {
            // Hash absent ou non-bcrypt (ex. placeholder d'un compte national non encore provisionné).
            return false;
        }
    }

    public void updatePassword(UUID adminId, String passwordHashed) {
        DSLContext context = newContext();
        context.update(FISHOLA_ADMIN)
                .set(FISHOLA_ADMIN.PASSWORD, passwordHashed)
                .where(FISHOLA_ADMIN.ID.equal(adminId))
                .execute();
    }

    public Optional<Boolean> authenticate(String rawEmail, String password) {
        String email = rawEmail.toLowerCase();
        Optional<FisholaAdmin> user = findByEmail(email);
        Optional<Boolean> result = user
                .map(FisholaAdmin::getPassword)
                .map(userPassword -> verifyPassword(password, userPassword));
        return result;
    }

    public Optional<FisholaAdmin> findById(UUID userId) {
        FisholaAdmin user = withDao(FisholaAdminDao.class, dao -> dao.findById(userId));
        Optional<FisholaAdmin> result = Optional.ofNullable(user);
        return result;
    }

    public List<FisholaAdmin> findAll() {
        List<FisholaAdmin> result = withDao(FisholaAdminDao.class, FisholaAdminDao::findAll);
        return result;
    }

    public boolean isValidUserId(UUID userId) {
        boolean result = withDao(FisholaAdminDao.class, dao -> dao.existsById(userId));
        return result;
    }

    public Optional<FisholaAdmin> findByEmail(String rawEmail) {
        String email = rawEmail.toLowerCase();
        FisholaAdmin user = withDao(FisholaAdminDao.class, dao -> dao.fetchOneByEmail(email));
        Optional<FisholaAdmin> result = Optional.ofNullable(user);
        return result;
    }

    public void create(String rawEmail, String passwordHashed, boolean canCreateAdmin, boolean isNationalAdmin, boolean isOperator, String[] departmentCodes) {
        String email = rawEmail.toLowerCase();
        FisholaAdminRecord inserted = withContext(context -> context.insertInto(FISHOLA_ADMIN,
                        FISHOLA_ADMIN.EMAIL, FISHOLA_ADMIN.PASSWORD, FISHOLA_ADMIN.CREATED_ON, FISHOLA_ADMIN.CAN_CREATE_ADMIN, FISHOLA_ADMIN.IS_NATIONAL_ADMIN, FISHOLA_ADMIN.IS_OPERATOR)
                .values(email, passwordHashed, LocalDateTime.now(), canCreateAdmin, isNationalAdmin, isOperator)
                .returning(FISHOLA_ADMIN.ID)
                .fetchOne());
        UUID insertedAdminId = inserted.getId();
        withDaoNoResult(FisholaAdminDepartmentsDao.class, dao -> {
            for (String departmentCode : departmentCodes) {
                dao.insert(new FisholaAdminDepartments(insertedAdminId, departmentCode));
            }
        });
    }


    /**
     * Change le rôle d'un compte staff (#376) sans toucher à son périmètre ni à ses
     * données : technicien (opérateur) ou administrateur départemental. Le droit de
     * gestion des comptes est retiré, à réattribuer explicitement.
     *
     * @param adminId  compte visé
     * @param operator true pour technicien, false pour administrateur départemental
     */
    public void changeRole(UUID adminId, boolean operator) {
        newContext().update(FISHOLA_ADMIN)
                .set(FISHOLA_ADMIN.IS_OPERATOR, operator)
                .set(FISHOLA_ADMIN.CAN_CREATE_ADMIN, false)
                .where(FISHOLA_ADMIN.ID.equal(adminId))
                .execute();
    }

    /**
     * Supprime un compte staff (#376). Les données qu'il a produites restent : les
     * captures validées gardent leur validation (sans le nom du validateur, conservé
     * par le journal d'activité), ses concours passent au compte qui le supprime.
     *
     * @param adminId     compte supprimé
     * @param successorId compte qui reprend ses concours
     */
    public void delete(UUID adminId, UUID successorId) {
        DSLContext context = newContext();
        context.execute("UPDATE catch SET validated_by = NULL WHERE validated_by = ?", adminId);
        context.execute("UPDATE survey_session SET created_by = NULL WHERE created_by = ?", adminId);
        context.execute("UPDATE gamification_badge_unlock SET attributed_by = NULL WHERE attributed_by = ?", adminId);
        context.execute("UPDATE competition SET created_by = ? WHERE created_by = ?", successorId, adminId);
        context.deleteFrom(FISHOLA_ADMIN).where(FISHOLA_ADMIN.ID.equal(adminId)).execute();
    }

    /** Codes département du périmètre d'un compte staff ; ensemble vide = aucune restriction (national). */
    public Set<String> getAllowedDepartments(UUID adminID) {
        return withDao(FisholaAdminDepartmentsDao.class, dao -> dao.fetchByFisholaAdminId(adminID).stream()
                .map(FisholaAdminDepartments::getDepartmentCode).collect(Collectors.toSet()));
    }

    /**
     * Entités hydro couvertes par le périmètre départemental d'un compte staff
     * (#159), départements élargis du buffer staff (#231, water_entity_department).
     * Sert au cloisonnement de l'import / de la saisie manuelle, qui raisonnent
     * encore par entité.
     */
    public Set<UUID> getAllowedWaterEntityIds(UUID adminID) {
        return withContext(context -> context
                .selectDistinct(WATER_ENTITY_DEPARTMENT.WATER_ENTITY_ID)
                .from(WATER_ENTITY_DEPARTMENT)
                .join(FISHOLA_ADMIN_DEPARTMENTS)
                    .on(FISHOLA_ADMIN_DEPARTMENTS.DEPARTMENT_CODE.eq(WATER_ENTITY_DEPARTMENT.DEPARTMENT_CODE))
                .where(FISHOLA_ADMIN_DEPARTMENTS.FISHOLA_ADMIN_ID.eq(adminID))
                .fetchSet(WATER_ENTITY_DEPARTMENT.WATER_ENTITY_ID));
    }

    public AdminProfileForAdmin toUserProfileForAdmin(FisholaAdmin input) {
        ImmutableAdminProfileForAdmin result = ImmutableAdminProfileForAdmin.builder()
                .id(input.getId())
                .email(input.getEmail())
                .canCreateAdmin(input.getCanCreateAdmin())
                .isNationalAdmin(input.getIsNationalAdmin())
                .isOperator(input.getIsOperator())
                .departmentCodes(this.getAllowedDepartments(input.getId()))
                .build();
        return result;
    }

    public void updateAdmin(UUID adminId, Boolean canCreateAdmin, Set<String> departmentCodes) {
        DSLContext context = newContext();
        context.update(FISHOLA_ADMIN)
                .set(FISHOLA_ADMIN.CAN_CREATE_ADMIN, canCreateAdmin)
                .where(FISHOLA_ADMIN.ID.equal(adminId))
                .returning(FISHOLA_ADMIN.ID)
                .fetchOne();

        context.deleteFrom(FISHOLA_ADMIN_DEPARTMENTS)
        .where(FISHOLA_ADMIN_DEPARTMENTS.FISHOLA_ADMIN_ID.equal(adminId))
        .execute();

        withDaoNoResult(FisholaAdminDepartmentsDao.class, dao -> {
            for (String departmentCode : departmentCodes == null ? Set.<String>of() : departmentCodes) {
                dao.insert(new FisholaAdminDepartments(adminId, departmentCode));
            }
        });
    }


    public void deleteAdmin(FisholaAdmin existingUser) {
        withDaoNoResult(FisholaAdminDao.class, dao -> dao.delete(existingUser));
    }
}
