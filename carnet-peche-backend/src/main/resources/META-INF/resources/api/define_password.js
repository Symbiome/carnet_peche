/*
 * Page « Définir votre mot de passe » (#376) : ouverte depuis l'e-mail envoyé au
 * titulaire d'un compte créé par un administrateur.
 */
(function () {
    var form = document.getElementById("define-password-form");
    var message = document.getElementById("define-password-message");
    var token = new URLSearchParams(window.location.search).get("t") || "";

    function show(text, success) {
        message.textContent = text;
        message.className = "message " + (success ? "success" : "failed");
        message.hidden = false;
    }

    function firstError(body) {
        var values = body ? Object.values(body) : [];
        return values.length ? values[0] : "Le mot de passe n'a pas pu être enregistré";
    }

    form.addEventListener("submit", function (event) {
        event.preventDefault();
        var password = form.password.value;
        if (password !== form.confirmation.value) {
            show("Les deux mots de passe ne correspondent pas", false);
            return;
        }
        fetch("v1/security/define-password", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ token: token, password: password })
        }).then(function (response) {
            if (response.ok) {
                form.hidden = true;
                show("Votre mot de passe est enregistré. Vous pouvez dès à présent vous connecter avec votre adresse e-mail et ce mot de passe.", true);
                return;
            }
            return response.json()
                .catch(function () { return null; })
                .then(function (body) { show(firstError(body), false); });
        }).catch(function () {
            show("Le serveur ne répond pas, réessayez dans quelques instants", false);
        });
    });
})();
