package fr.inrae.fishola.rest.security;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2026 INRAE - UMR CARRTEL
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


import fr.inrae.fishola.database.UsersDao;
import fr.inrae.fishola.entities.tables.pojos.FisholaUser;
import fr.inrae.fishola.rest.AbstractCarnetResource;
import fr.inrae.fishola.rest.JwtHelper;
import io.agroal.api.AgroalDataSource;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ManagedContext;
import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.restassured.specification.RequestSpecification;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.core.MediaType;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Gestion des comptes depuis le back-office (#376) : création d'un pêcheur ou d'un
 * technicien avec e-mail pour définir le mot de passe, suppression d'un technicien ou
 * d'un administrateur, changement de rôle ; cloisonnement départemental, pas d'action
 * sur son propre compte, pas d'escalade vers le national.
 */
@QuarkusTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AccountManagementTest {

    private static final String USERS = "/api/v1/security/users";
    private static final String ADMINS = "/api/v1/admin";
    private static final String OPERATORS = "/api/v1/admin/operators";
    private static final String EMAIL_DOMAIN = "@account-management.test";

    @Inject
    JwtHelper jwtHelper;

    @Inject
    AgroalDataSource dataSource;

    @Inject
    UsersDao usersDao;

    @Inject
    AccountInvitationService invitationService;

    private UUID nationalId;
    private UUID ainAdminId;
    private UUID ainAdminWithoutAccountRightId;
    private UUID ainPeerAdminId;
    private UUID ainOperatorId;
    private UUID juraOperatorId;
    private UUID waterEntityId;
    private final List<UUID> seededIds = new ArrayList<>();

    @BeforeEach
    @Transactional
    void seedAccounts() {
        nationalId = seedStaff("national", true, true, false, null);
        ainAdminId = seedStaff("ain-admin", true, false, false, "01");
        ainAdminWithoutAccountRightId = seedStaff("ain-admin-no-right", false, false, false, "01");
        ainPeerAdminId = seedStaff("ain-peer-admin", false, false, false, "01");
        ainOperatorId = seedStaff("ain-operator", false, false, true, "01");
        juraOperatorId = seedStaff("jura-operator", false, false, true, "39");
        waterEntityId = UUID.randomUUID();
        context().execute("INSERT INTO water_entity (id, name, kind, water_entity_code, export_as) "
                + "VALUES (?, 'AM Ain', 'FLOWING', ?, 'AM Ain')", waterEntityId, "AM" + waterEntityId.toString().substring(0, 8));
    }

    @AfterEach
    @Transactional
    void cleanup() {
        DSLContext ctx = context();
        ctx.execute("DELETE FROM competition WHERE water_entity_id = ?", waterEntityId);
        ctx.execute("DELETE FROM water_entity WHERE id = ?", waterEntityId);
        ctx.execute("DELETE FROM fishola_admin WHERE email LIKE ?", "%" + EMAIL_DOMAIN);
        ctx.execute("DELETE FROM fishola_user WHERE email LIKE ?", "%" + EMAIL_DOMAIN);
    }

    @AfterAll
    @Transactional
    void cleanupAuditLog() {
        for (UUID id : seededIds) {
            context().execute("DELETE FROM audit_log WHERE actor_id = ? OR entity_id = ?", id, id);
        }
    }

    @Test
    void departmentalAdminCreatesAnAnglerOfHisDepartment() {
        as(ainAdminId).body(Map.of("email", "new-angler" + EMAIL_DOMAIN, "firstName", "Léa",
                        "lastName", "Martin", "postalCode", "01160"))
                .when().post(USERS).then().statusCode(200);

        var angler = findAngler("new-angler" + EMAIL_DOMAIN);
        assertEquals("Léa M.", angler.getPseudo());
        assertEquals("01160", angler.getPostalCode());
        assertTrue(auditLogged("user.create", ainAdminId, null));
    }

    @Test
    void anglerCreationIsRefusedOutsideThePerimeter() {
        as(ainAdminId).body(Map.of("email", "jura-angler" + EMAIL_DOMAIN, "firstName", "Léa", "postalCode", "39240"))
                .when().post(USERS).then().statusCode(403);
        as(ainAdminWithoutAccountRightId).body(Map.of("email", "no-right" + EMAIL_DOMAIN, "firstName", "Léa",
                        "postalCode", "01160"))
                .when().post(USERS).then().statusCode(403);
        assertFalse(context().fetchExists(context().selectOne().from("fishola_user")
                .where("email = ?", "jura-angler" + EMAIL_DOMAIN)));
    }

    @Test
    void invitedAnglerDefinesHisPasswordOnce() {
        String email = "invited" + EMAIL_DOMAIN;
        as(nationalId).body(Map.of("email", email, "firstName", "Léa"))
                .when().post(USERS).then().statusCode(200);
        assertFalse(authenticates(email, "un-mot-de-passe"));
        String token = withRequestContext(() -> invitationService.invitationToken(email,
                AccountInvitationService.InvitedAccount.ANGLER, findAngler(email).getPassword()));

        definePassword(token, "un-mot-de-passe").statusCode(204);

        assertTrue(authenticates(email, "un-mot-de-passe"));
        definePassword(token, "un-autre-mot-de-passe").statusCode(400)
                .body("password", equalTo(AccountInvitationService.LINK_ALREADY_USED));
        definePassword("pas-un-jeton", "un-mot-de-passe").statusCode(400)
                .body("password", equalTo(AccountInvitationService.INVALID_LINK));
    }

    @Test
    void departmentalAdminCreatesAnOperatorWhoReceivesAnInvitation() {
        String email = "new-operator" + EMAIL_DOMAIN;
        as(ainAdminId).body(Map.of("email", email)).when().post(OPERATORS).then().statusCode(200);

        var operator = context().fetchOne("SELECT id, is_operator FROM fishola_admin WHERE email = ?", email);
        assertEquals(Boolean.TRUE, operator.get("is_operator", Boolean.class));
        assertEquals("01", context().fetchValue("SELECT department_code FROM fishola_admin_departments "
                + "WHERE fishola_admin_id = ?", operator.get("id", UUID.class)));
    }

    @Test
    void departmentalAdminDeletesAnOperatorOfHisDepartmentAndKeepsItsData() {
        context().execute("INSERT INTO competition (name, competition_date, water_entity_id, federation_name, created_by) "
                + "VALUES ('Concours', current_date, ?, 'Fédé', ?)", waterEntityId, ainOperatorId);

        as(ainAdminId).when().delete(OPERATORS + "/" + ainOperatorId).then().statusCode(204);

        assertFalse(exists(ainOperatorId));
        assertEquals(ainAdminId, context().fetchValue(
                "SELECT created_by FROM competition WHERE water_entity_id = ?", waterEntityId));
        assertTrue(auditLogged("operator.delete", ainAdminId, ainOperatorId));
    }

    @Test
    void departmentalAdminDeletesAPeerAdminButNotANational() {
        as(ainAdminId).when().delete(ADMINS + "/" + ainPeerAdminId).then().statusCode(204);
        as(ainAdminId).when().delete(ADMINS + "/" + nationalId).then().statusCode(403);
        assertFalse(exists(ainPeerAdminId));
        assertTrue(exists(nationalId));
    }

    @Test
    void deletionIsRefusedOutsideThePerimeterAndForOwnAccount() {
        as(ainAdminId).when().delete(OPERATORS + "/" + juraOperatorId).then().statusCode(403);
        as(ainAdminId).when().delete(ADMINS + "/" + ainAdminId).then().statusCode(403);
        as(nationalId).when().delete(ADMINS + "/" + nationalId).then().statusCode(403);
        as(ainAdminWithoutAccountRightId).when().delete(OPERATORS + "/" + ainOperatorId).then().statusCode(403);
        assertTrue(exists(juraOperatorId));
        assertTrue(exists(ainAdminId));
        assertTrue(exists(ainOperatorId));
    }

    @Test
    void departmentalAdminPromotesAnOperatorWithoutRecreatingTheAccount() {
        as(ainAdminId).body(Map.of("role", "DEPARTMENTAL_ADMIN"))
                .when().put(ADMINS + "/" + ainOperatorId + "/role").then().statusCode(204);

        var promoted = context().fetchOne("SELECT is_operator, can_create_admin FROM fishola_admin WHERE id = ?", ainOperatorId);
        assertEquals(Boolean.FALSE, promoted.get("is_operator", Boolean.class));
        assertEquals(Boolean.FALSE, promoted.get("can_create_admin", Boolean.class));
        assertEquals("01", context().fetchValue("SELECT department_code FROM fishola_admin_departments "
                + "WHERE fishola_admin_id = ?", ainOperatorId));
        assertTrue(auditLogged("admin.role.change", ainAdminId, ainOperatorId));

        as(ainAdminId).body(Map.of("role", "OPERATOR"))
                .when().put(ADMINS + "/" + ainOperatorId + "/role").then().statusCode(204);
        assertEquals(Boolean.TRUE, context().fetchValue("SELECT is_operator FROM fishola_admin WHERE id = ?", ainOperatorId));
    }

    @Test
    void roleChangeIsRefusedOutsideThePerimeterForOwnAccountAndTowardsNational() {
        as(ainAdminId).body(Map.of("role", "DEPARTMENTAL_ADMIN"))
                .when().put(ADMINS + "/" + juraOperatorId + "/role").then().statusCode(403);
        as(ainAdminId).body(Map.of("role", "OPERATOR"))
                .when().put(ADMINS + "/" + ainAdminId + "/role").then().statusCode(403);
        as(ainAdminId).body(Map.of("role", "NATIONAL_ADMIN"))
                .when().put(ADMINS + "/" + ainOperatorId + "/role").then().statusCode(400);
        as(nationalId).body(Map.of("role", "OPERATOR"))
                .when().put(ADMINS + "/" + ainAdminId + "/role").then().statusCode(204);
        assertEquals(Boolean.TRUE, context().fetchValue("SELECT is_operator FROM fishola_admin WHERE id = ?", ainAdminId));
    }

    private UUID seedStaff(String name, boolean canCreateAdmin, boolean national, boolean operator, String department) {
        UUID id = UUID.randomUUID();
        seededIds.add(id);
        context().execute("INSERT INTO fishola_admin (id, email, password, created_on, can_create_admin, "
                        + "is_national_admin, is_operator) VALUES (?, ?, 'x', now(), ?, ?, ?)",
                id, name + "-" + id + EMAIL_DOMAIN, canCreateAdmin, national, operator);
        if (department != null) {
            context().execute("INSERT INTO fishola_admin_departments (fishola_admin_id, department_code) VALUES (?, ?)",
                    id, department);
        }
        return id;
    }

    private RequestSpecification as(UUID adminId) {
        String token = withRequestContext(() -> jwtHelper.createAdminToken(adminId));
        return given().cookie(AbstractCarnetResource.ADMIN_AUTHENTICATION_COOKIE_NAME, token)
                .contentType(MediaType.APPLICATION_JSON);
    }

    private io.restassured.response.ValidatableResponse definePassword(String token, String password) {
        return given().contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("token", token, "password", password))
                .when().post("/api/v1/security/define-password").then();
    }

    private static <T> T withRequestContext(Supplier<T> work) {
        ManagedContext requestContext = Arc.container().requestContext();
        requestContext.activate();
        try {
            return work.get();
        } finally {
            requestContext.deactivate();
        }
    }

    private FisholaUser findAngler(String email) {
        return QuarkusTransaction.requiringNew().call(() -> usersDao.findByEmail(email).orElseThrow());
    }

    private boolean authenticates(String email, String password) {
        return QuarkusTransaction.requiringNew().call(() -> usersDao.authenticate(email, password).orElseThrow());
    }

    private boolean exists(UUID adminId) {
        return context().fetchExists(context().selectOne().from("fishola_admin").where("id = ?", adminId));
    }

    private boolean auditLogged(String action, UUID actorId, UUID entityId) {
        return context().fetchExists(context().selectOne().from("audit_log")
                .where("action = ?", action)
                .and("actor_id = ?", actorId)
                .and(entityId == null ? DSL.noCondition() : DSL.condition("entity_id = ?", entityId)));
    }

    private DSLContext context() {
        return DSL.using(dataSource, SQLDialect.POSTGRES);
    }
}
