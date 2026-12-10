<!--
  #%L
  Carnet de pêche :: Admin
  %%
  Copyright (C) 2019 - 2021 INRAE - UMR CARRTEL
  %%
  This program is free software: you can redistribute it and/or modify
  it under the terms of the GNU Affero General Public License as published by
  the Free Software Foundation, either version 3 of the License, or
  (at your option) any later version.

  This program is distributed in the hope that it will be useful,
  but WITHOUT ANY WARRANTY; without even the implied warranty of
  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
  GNU General Public License for more details.

  You should have received a copy of the GNU Affero General Public License
  along with this program.  If not, see <http://www.gnu.org/licenses/>.
  #L%
  -->
<template>
  <div class="lakes">
    <b-button
      type="is-primary"
      @click="copyMails"
      class="contact-button"
    >
      Copier les emails de tous les utilisateurs acceptant d'être contactés
    </b-button>
    <Referential
      name="Utilisateurs"
      url="/v1/security/users"
      :columns="userColumns"
      @elements-loaded="usersLoaded"
      :editable="isNationalAdmin"
      :creatable="canManageAccounts"
      :createElement="createAngler"
      :canDelete="true"
    ></Referential>
  </div>
</template>

<script setup lang="ts">
import Referential from "@/components/Referential.vue";
import BackendService from "@/services/BackendService";
import { useToast } from "buefy";
import { onMounted, ref } from "vue";

const Toast = useToast();

// #188 (E1) : liste ouverte à tout le staff (bornée côté back-end) ; modification et
// suppression des comptes pêcheurs réservées à l'administrateur national.
const isNationalAdmin = ref(false);
// #376 : création d'un pêcheur par les administrateurs qui gèrent les comptes.
const canManageAccounts = ref(false);

onMounted(async () => {
  const loggedAdmin = await BackendService.backendGet("/v1/admin/check");
  isNationalAdmin.value = loggedAdmin.isNationalAdmin;
  canManageAccounts.value = loggedAdmin.isNationalAdmin || loggedAdmin.canCreateAdmins;
});

function createAngler(): any {
  return {
    name: "Nouveau pêcheur",
    firstName: "",
    lastName: "",
    email: "",
    postalCode: "",
  };
}

const userEmails = ref("");
const userColumns: any[] = [
  {
    field: "id",
    label: "Identifiant",
    visible: false,
    readOnly: true,
    showItemIfFunction: (user: any) => !!user.id,
  },
  {
    field: "firstName",
    label: "Prénom",
    readOnlyIfFunction: (user: any) => !!user.id,
    searchable: true,
  },
  {
    field: "lastName",
    label: "Nom",
    readOnlyIfFunction: (user: any) => !!user.id,
    searchable: true,
  },
  {
    field: "email",
    label: "E-mail",
    readOnlyIfFunction: (user: any) => !!user.id,
    searchable: true,
    helpMessage: "Le pêcheur reçoit un e-mail pour définir son mot de passe.",
  },
  {
    field: "gender",
    label: "Genre",
    readOnly: true,
    searchable: true,
    visible: false,
    showItemIfFunction: (user: any) => !!user.id,
  },
  {
    field: "birthYear",
    label: "Année de naissance",
    visible: false,
    readOnly: true,
    showItemIfFunction: (user: any) => !!user.id,
  },
  {
    field: "postalCode",
    label: "Code postal",
    visible: false,
    readOnlyIfFunction: (user: any) => !!user.id,
    helpMessage: "Rattache le pêcheur à un département : obligatoire pour un administrateur départemental."
  },
  {
    field: "excludeFromExports",
    label: "Exclu des exports",
    isABoolean: true,
    showItemIfFunction: (user: any) => !!user.id,
  },
  {
    field: "createdOn",
    label: "Date de création",
    isADate: true,
    readOnly: true,
    showItemIfFunction: (user: any) => !!user.id,
  }
];

function usersLoaded(zeUsers: any[]) {
    userEmails.value = zeUsers
      .filter(u => u.acceptsEmailNotifications)
      .map(u => u.email)
      .join(";");
  }

  function copyMails() {
    navigator.clipboard.writeText(userEmails.value);
    const nbUsers = userEmails.value.split(";").length;
    Toast.open({
      message:
        "Les emails des " +
        nbUsers +
        " utilisateurs acceptant d'être contactés par mails ont été copiés dans votre presse-papier. Vous pouvez les coller directement dans le champ 'destinataire' de votre email.",
      type: "is-success",
      duration: 7000
    });
  }
</script>

<style scoped lang="less">
.contact-button {
  position: absolute;
  right: 40px;
  top: 80px;
  z-index: 2;
  box-shadow: 0 0 5px 15px #fff;
}
</style>
