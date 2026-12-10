package fr.inrae.fishola.database;

/*-
 * #%L
 * Carnet de pêche :: Backend
 * %%
 * Copyright (C) 2019 - 2021 INRAE - UMR CARRTEL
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
import fr.inrae.fishola.entities.Sequences;
import fr.inrae.fishola.entities.enums.Gender;
import fr.inrae.fishola.entities.tables.daos.FisholaUserDao;
import fr.inrae.fishola.entities.tables.daos.FisholaUserFavoriteWaterEntitiesDao;
import fr.inrae.fishola.entities.tables.pojos.FisholaUser;
import fr.inrae.fishola.entities.tables.pojos.FisholaUserFavoriteWaterEntities;
import fr.inrae.fishola.entities.tables.pojos.WaterEntity;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import org.jboss.logging.Logger;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static fr.inrae.fishola.entities.Tables.FISHOLA_USER;
import static fr.inrae.fishola.entities.Tables.FISHOLA_USER_FAVORITE_WATER_ENTITIES;
import static fr.inrae.fishola.entities.Tables.FISHOLA_USER_LICENCES;
import static fr.inrae.fishola.entities.Tables.RUNNING_TRIP_DRAFT;
import static fr.inrae.fishola.entities.Tables.WATER_ENTITY;

@Singleton
public class UsersDao extends AbstractCarnetDao {

    @Inject
    protected Logger log;
    public String hashPassword(String password) {
        int cost = config.passwordHashCost();
        String result = BCrypt.withDefaults().hashToString(cost, password.toCharArray());
        return result;
    }

    protected boolean verifyPassword(String plain, String hashed) {
        try {
            BCrypt.Result result = BCrypt.verifyer().verify(plain.toCharArray(), hashed);
            boolean verified = result.verified;
            return verified;
        } catch (Exception eee) {
            log.error(eee);
            return false;
        }
    }

    public Optional<Boolean> authenticate(String rawEmail, String password) {
        String email = rawEmail.toLowerCase();
        Optional<FisholaUser> user = findByEmail(email);
        Optional<Boolean> result = user
                .map(FisholaUser::getPassword)
                .map(userPassword -> verifyPassword(password, userPassword));
        return result;
    }

    public Optional<FisholaUser> findById(UUID userId) {
        FisholaUser user = withDao(FisholaUserDao.class, dao -> dao.findById(userId));
        Optional<FisholaUser> result = Optional.ofNullable(user);
        return result;
    }

    public List<FisholaUser> findAll() {
        List<FisholaUser> result = withDao(FisholaUserDao.class, FisholaUserDao::findAll);
        return result;
    }

    public boolean isValidUserId(UUID userId) {
        boolean result = withDao(FisholaUserDao.class, dao -> dao.existsById(userId));
        return result;
    }

    public Optional<FisholaUser> findByEmail(String rawEmail) {
        String email = rawEmail.toLowerCase();
        FisholaUser user = withDao(FisholaUserDao.class, dao -> dao.fetchOneByEmail(email));
        Optional<FisholaUser> result = Optional.ofNullable(user);
        return result;
    }

    public void create(String firstName, String lastName, String pseudo, String rawEmail, String passwordHashed, boolean acceptsMailNotifications, String postalCode, Integer birthYear) {
        String email = rawEmail.toLowerCase();
        withContext(context -> context.insertInto(FISHOLA_USER,
                FISHOLA_USER.FIRST_NAME, FISHOLA_USER.LAST_NAME, FISHOLA_USER.PSEUDO, FISHOLA_USER.EMAIL, FISHOLA_USER.PASSWORD, FISHOLA_USER.CREATED_ON, FISHOLA_USER.ACCEPTS_MAIL_NOTIFICATIONS, FISHOLA_USER.POSTAL_CODE, FISHOLA_USER.BIRTH_YEAR)
                .values(firstName, lastName, pseudo, email, passwordHashed, LocalDateTime.now(), acceptsMailNotifications, postalCode, birthYear)
                .execute());
    }

    public void updateUser(FisholaUser existingUser) {
        withDaoNoResult(FisholaUserDao.class, dao -> dao.update(existingUser));
    }

    public void deleteUser(FisholaUser existingUser) {
        withDaoNoResult(FisholaUserDao.class, dao -> dao.delete(existingUser));
    }

    /**
     * Anonymise le compte pêcheur : supprime toutes les données personnelles identifiantes
     * (identité, contact, code postal, permis de pêche téléversés, sortie en cours non
     * validée #378) mais conserve sorties et
     * prises pour les statistiques (arbitrage UFBRMC A9, #188).
     */
    public void safeDeleteByAnonymiseUser(FisholaUser existingUser ) {
        // Anonymise user but keep his fishing data so that we can still make stat
        existingUser.setAcceptsMailNotifications(false);
        existingUser.setBirthYear(1920);
        existingUser.setPseudo("Anonymisé");
        existingUser.setEmail(existingUser.getId().toString().replace("-", "") + "@anonymised.fr");
        existingUser.setGender(Gender.NonBinary);
        existingUser.setFirstName("Anonymisé");
        existingUser.setLastName("Anonymisé");
        existingUser.setPostalCode(null);
        withDaoNoResult(FisholaUserDao.class, dao -> dao.update(existingUser));
        withContextNoResult(context -> context.deleteFrom(FISHOLA_USER_LICENCES)
                .where(FISHOLA_USER_LICENCES.USER_ID.eq(existingUser.getId()))
                .execute());
        withContextNoResult(context -> context.deleteFrom(RUNNING_TRIP_DRAFT)
                .where(RUNNING_TRIP_DRAFT.OWNER_ID.eq(existingUser.getId()))
                .execute());
    }

    public void increaseSampleBaseId(UUID userId) {
        withContextNoResult(context -> {
            int nextSampleBaseId = context.nextval(Sequences.SAMPLE_BASE_ID_SEQUENCE).intValue();
            context.update(FISHOLA_USER)
                    .set(FISHOLA_USER.SAMPLE_BASE_ID, nextSampleBaseId)
                    .where(FISHOLA_USER.ID.eq(userId))
                    .execute();
        });
    }

    public List<FisholaUser> findAllUsersAllowingCourriel() {
       return withDao(FisholaUserDao.class, dao -> dao.fetchByAcceptsMailNotifications(true));
    }

    public List<WaterEntity> getFavoriteWaterEntities(UUID userUUID) {
        return withContext(context-> context.select(WATER_ENTITY.asterisk())
        .from(WATER_ENTITY)
        .join(FISHOLA_USER_FAVORITE_WATER_ENTITIES)
        .on(FISHOLA_USER_FAVORITE_WATER_ENTITIES.FISHOLA_USER_ID.eq(userUUID)
                .and(WATER_ENTITY.ID.eq(FISHOLA_USER_FAVORITE_WATER_ENTITIES.WATER_ENTITY_ID)))
                .orderBy(WATER_ENTITY.NAME)
        .fetchInto(WaterEntity.class));
    }

    public void updateFavoriteWaterEntities(UUID userUUID, Set<UUID> newFavoriteWaterEntityIds) {
        withDaoNoResult(FisholaUserFavoriteWaterEntitiesDao.class, dao -> {
            List<FisholaUserFavoriteWaterEntities> oldFavoriteWaterEntities =  dao.fetchByFisholaUserId(userUUID);
            Set<UUID> oldFavoriteWaterEntityIds = oldFavoriteWaterEntities.stream()
                    .map(FisholaUserFavoriteWaterEntities::getWaterEntityId)
                    .collect(Collectors.toSet());

            // Delete removed favorites
            oldFavoriteWaterEntities.stream()
                    .filter(fav -> !newFavoriteWaterEntityIds.contains(fav.getWaterEntityId()))
                    .forEach(dao::delete);

            // Add new favorites
            newFavoriteWaterEntityIds.stream()
                    .filter(id -> !oldFavoriteWaterEntityIds.contains(id))
                    .map(id -> new FisholaUserFavoriteWaterEntities(userUUID, id))
                    .forEach(dao::insert);
        });
    }

    public List<FisholaUser> findByPseudo(String pseudo) {
        return withDao(FisholaUserDao.class, dao -> dao.fetchByPseudo(pseudo));
    }

    /**
     * Pseudo par défaut d'un pêcheur dont le compte est créé pour lui (import #192,
     * back-office #376) : prénom et initiale du nom, suffixé d'un numéro s'il est déjà
     * pris. Le pêcheur peut le changer ensuite dans son profil.
     *
     * @param firstName prénom
     * @param lastName  nom, ou null
     * @return un pseudo libre
     */
    public String uniquePseudo(String firstName, String lastName) {
        String base = lastName == null ? firstName : "%s %s.".formatted(firstName, lastName.charAt(0));
        String candidate = base;
        for (int suffix = 2; !findByPseudo(candidate).isEmpty(); suffix++) {
            candidate = "%s %d".formatted(base, suffix);
        }
        return candidate;
    }
}
