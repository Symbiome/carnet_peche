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

import com.auth0.jwt.exceptions.JWTVerificationException;
import fr.inrae.fishola.CarnetConfiguration;
import fr.inrae.fishola.database.AdminDao;
import fr.inrae.fishola.database.UsersDao;
import fr.inrae.fishola.entities.tables.pojos.FisholaAdmin;
import fr.inrae.fishola.entities.tables.pojos.FisholaUser;
import fr.inrae.fishola.exceptions.CarnetTechnicalException;
import fr.inrae.fishola.mails.CarnetMail;
import fr.inrae.fishola.mails.MailService;
import fr.inrae.fishola.rest.JwtHelper;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.servlet.http.HttpServletRequest;
import org.apache.commons.lang3.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Compte créé par un administrateur (#376) : le titulaire reçoit un e-mail avec un
 * lien pour définir lui-même son mot de passe.
 *
 * <p>Le compte est créé avec un mot de passe « en attente » : le hash d'un secret
 * aléatoire jamais communiqué, qui ne permet aucune connexion. Le lien porte
 * l'empreinte de ce hash, il ne sert donc qu'une fois : après la définition du mot de
 * passe, l'empreinte ne correspond plus.
 */
@Singleton
public class AccountInvitationService {

    static final String TOKEN_SUBJECT = "define-password";
    static final int VALIDITY_DAYS = 7;
    static final String INVALID_LINK = "Ce lien n'est plus valide : demandez à un administrateur de vous renvoyer une invitation";
    static final String LINK_ALREADY_USED = "Ce lien a déjà servi : votre mot de passe est défini";

    private static final String CLAIM_EMAIL = "email";
    private static final String CLAIM_ACCOUNT = "account";
    private static final String CLAIM_PENDING = "pending";

    /** Type du compte invité : application pêcheur ou back-office. */
    public enum InvitedAccount {
        ANGLER("l'application Carnet de pêche"),
        STAFF("le back-office Carnet de pêche");

        private final String label;

        InvitedAccount(String label) {
            this.label = label;
        }
    }

    @Inject
    protected JwtHelper jwtHelper;

    @Inject
    protected MailService mailService;

    @Inject
    protected CarnetConfiguration config;

    @Inject
    protected UsersDao usersDao;

    @Inject
    protected AdminDao adminDao;

    /**
     * Mot de passe d'un compte qui attend que son titulaire définisse le sien.
     *
     * @return le hash bcrypt d'un secret aléatoire
     */
    public String newPendingPasswordHash() {
        return adminDao.hashPassword(UUID.randomUUID().toString());
    }

    /**
     * Envoie au titulaire le lien qui lui permet de définir son mot de passe.
     *
     * @param request             requête courante, pour l'URL publique du backend
     * @param email               e-mail du compte créé
     * @param account             type du compte créé
     * @param pendingPasswordHash mot de passe en attente stocké sur le compte
     * @param firstName           prénom du titulaire, ou null
     */
    public void sendInvitation(HttpServletRequest request, String email, InvitedAccount account,
                               String pendingPasswordHash, String firstName) {
        String token = invitationToken(email, account, pendingPasswordHash);
        String link = "%s?t=%s".formatted(config.getApiUrl("/api/define_password.html", request), token);
        CarnetMail mail = mailService.newMailFromTemplate("emails/account-invitation.html", Map.<String, Object>of(
                        "defineLink", link,
                        "greeting", StringUtils.isBlank(firstName) ? "Bonjour," : "Bonjour " + firstName + ",",
                        "accountLabel", account.label,
                        "email", email,
                        "validityDays", VALIDITY_DAYS))
                .addTos(email)
                .subject("Carnet de pêche - Création de votre compte")
                .build();
        mailService.sendMail(mail);
    }

    /**
     * Jeton du lien d'invitation : désigne le compte et son mot de passe en attente.
     *
     * @param email               e-mail du compte
     * @param account             type du compte
     * @param pendingPasswordHash mot de passe en attente stocké sur le compte
     * @return le jeton signé, valable {@link #VALIDITY_DAYS} jours
     */
    String invitationToken(String email, InvitedAccount account, String pendingPasswordHash) {
        Map<String, String> claims = Map.of(
                CLAIM_EMAIL, email,
                CLAIM_ACCOUNT, account.name(),
                CLAIM_PENDING, fingerprint(pendingPasswordHash));
        return jwtHelper.createCustomToken(TOKEN_SUBJECT, VALIDITY_DAYS * 24, claims);
    }

    /**
     * Définit le mot de passe du compte désigné par le lien d'invitation.
     *
     * @param token    jeton du lien reçu par e-mail
     * @param password mot de passe choisi par le titulaire
     * @return le message d'erreur à afficher, vide si le mot de passe est défini
     */
    public Optional<String> definePassword(String token, String password) {
        Map<String, String> claims;
        try {
            claims = jwtHelper.verifyCustomToken(TOKEN_SUBJECT, StringUtils.trimToEmpty(token));
        } catch (JWTVerificationException | CarnetTechnicalException | IllegalArgumentException e) {
            return Optional.of(INVALID_LINK);
        }
        Optional<String> passwordError = AccountRules.passwordError(password);
        if (passwordError.isPresent()) {
            return passwordError;
        }
        String email = StringUtils.trimToEmpty(claims.get(CLAIM_EMAIL));
        String pending = StringUtils.trimToEmpty(claims.get(CLAIM_PENDING));
        if (InvitedAccount.STAFF.name().equals(claims.get(CLAIM_ACCOUNT))) {
            return defineStaffPassword(email, pending, password);
        }
        return defineAnglerPassword(email, pending, password);
    }

    private Optional<String> defineStaffPassword(String email, String pending, String password) {
        Optional<FisholaAdmin> admin = adminDao.findByEmail(email);
        if (admin.isEmpty()) {
            return Optional.of(INVALID_LINK);
        }
        if (!fingerprint(admin.get().getPassword()).equals(pending)) {
            return Optional.of(LINK_ALREADY_USED);
        }
        adminDao.updatePassword(admin.get().getId(), adminDao.hashPassword(password));
        return Optional.empty();
    }

    private Optional<String> defineAnglerPassword(String email, String pending, String password) {
        Optional<FisholaUser> user = usersDao.findByEmail(email);
        if (user.isEmpty()) {
            return Optional.of(INVALID_LINK);
        }
        if (!fingerprint(user.get().getPassword()).equals(pending)) {
            return Optional.of(LINK_ALREADY_USED);
        }
        user.get().setPassword(usersDao.hashPassword(password));
        usersDao.updateUser(user.get());
        return Optional.empty();
    }

    private static String fingerprint(String passwordHash) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(StringUtils.trimToEmpty(passwordHash).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
