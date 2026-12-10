<!--
  #%L
  Carnet de pêche :: Admin
  %%
  Copyright (C) 2019 - 2025 INRAE - UMR CARRTEL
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
  <Referential
    v-if="loaded"
    name="Techniciens"
    url="/v1/admin/operators"
    @elements-loaded="computeDepartmentNames"
    :columns="operatorColumns"
    :createElement="createOperator"
    :editable="canManageOperators"
    :canDelete="canManageOperators"
    :rowActions="rowActions"
  ></Referential>
</template>

<script setup lang="ts">
import Referential from "@/components/Referential.vue";
import BackendService from "@/services/BackendService";
import { changeStaffRole } from "@/services/StaffRoleService";
import { RowAction } from "@/components/RowAction";
import { useDialog, useToast } from "buefy";
import { ref, Ref } from "vue";

const Dialog = useDialog();
const Toast = useToast();

const departmentCodeToNameMap = ref(new Map<string, string>());
const loaded = ref(false);
const canManageOperators = ref(false);
const isNationalAdmin = ref(false);
const ownDepartmentNames = ref("");
const operatorColumns: Ref<any[]> = ref([]);
// #376 : un technicien passe administrateur départemental sans recréer son compte.
const rowActions: RowAction[] = [{
  label: "Changer le rôle : passer administrateur départemental",
  icon: "account-arrow-up",
  visible: () => canManageOperators.value,
  run: (operator) => changeStaffRole(operator, "DEPARTMENTAL_ADMIN", Dialog, Toast),
}];

loadDepartments();

async function loadDepartments() {
  const admin = await BackendService.backendGet("/v1/admin/check");
  // Les opérateurs sont gérés par les mêmes profils que les administrateurs.
  canManageOperators.value = admin.isNationalAdmin || admin.canCreateAdmins;
  isNationalAdmin.value = admin.isNationalAdmin;
  // Périmètre exprimé en départements (#159) : on ne charge plus tout le référentiel hydro.
  const departments = await BackendService.backendGet("/v1/referential/departments");
  const departmentOptions: any[] = [];
  departments.forEach((d: any) => {
    departmentOptions.push({
      id: d.code,
      label: d.code + " — " + d.name
    });
    departmentCodeToNameMap.value.set(d.code, d.name);
  });
  // #164 : un opérateur créé/édité par un admin régional hérite intégralement de son
  // périmètre (imposé côté backend) — affiché ici en lecture seule, pas de sélection.
  ownDepartmentNames.value = (admin.departmentCodes ?? [])
    .map((code: string) => code + " — " + departmentCodeToNameMap.value.get(code))
    .join(", ");

  operatorColumns.value = [
    {
      field: "id",
      label: "Identifiant",
      visible: false,
      readOnly: true,
      hiddenInPopup: true
    },
    {
      field: "email",
      label: "E-mail",
      searchable: true,
      readOnlyIfFunction: (operator) => { return operator.id; },
      helpMessage: "Le titulaire reçoit un e-mail pour définir son mot de passe.",
    },
    {
      field: "departmentNames",
      label: "Départements",
      searchable: true,
      readOnly: true,
      // #164 : un admin régional ne choisit pas les départements, il n'a donc que ce
      // champ de lecture (le multi-select ci-dessous est réservé au national admin).
      showItemIfFunction: () => !isNationalAdmin.value,
      helpMessage: "Rattachement automatique à vos départements : un administrateur régional ne peut pas choisir les départements d'un technicien.",
    },
    {
      // Le backend (RegisterAdminBean / AdminProfileForAdmin) lit et renvoie « departmentCodes ».
      field: "departmentCodes",
      label: "Départements",
      isArray: true,
      visible: false,
      showItemIfFunction: () => isNationalAdmin.value,
      arrayOptions: departmentOptions,
      possibleValuesForItemFunction: (operator) => {
        return operator.departmentCodes ?? [];
      },
    },
    {
      field: "createdOn",
      label: "Date de création",
      isADate: true,
      readOnly: true,
      visible: false,
      hiddenInPopup: true
    }
  ];
  loaded.value = true;
}

function computeDepartmentNames(operators: any[]) {
  operators.forEach(operator => {
    // Libellé des confirmations de suppression.
    operator.name = operator.email;
    operator.departmentNames = (operator.departmentCodes ?? [])
      .map((code: string) => code + " — " + departmentCodeToNameMap.value.get(code))
      .join(", ");
  });
}

function createOperator(): any {
  return {
    name: "Nouveau technicien",
    email: "",
    departmentCodes: [],
    departmentNames: ownDepartmentNames.value
  };
}
</script>
