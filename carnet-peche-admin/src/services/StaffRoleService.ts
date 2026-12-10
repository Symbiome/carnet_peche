import BackendService from "@/services/BackendService";
import { describeBackendError } from "@/utils/utils";

export type StaffRole = "OPERATOR" | "DEPARTMENTAL_ADMIN";

const ROLE_LABELS: Record<StaffRole, string> = {
  OPERATOR: "technicien",
  DEPARTMENTAL_ADMIN: "administrateur départemental",
};

/**
 * Changement de rôle d'un compte staff (#376), après confirmation : le compte, son
 * périmètre et ses données sont conservés.
 *
 * @param account compte visé (id, email)
 * @param role    nouveau rôle
 * @param dialog  Dialog Buefy de l'écran
 * @param toast   Toast Buefy de l'écran
 * @returns true si le rôle a changé
 */
export function changeStaffRole(account: any, role: StaffRole, dialog: any, toast: any): Promise<boolean> {
  const label = ROLE_LABELS[role];
  return new Promise((resolve) => {
    dialog.confirm({
      title: "Changer le rôle",
      message: `Passer <b>${escapeHtml(account.email)}</b> au rôle de ${label} ? `
        + "Le compte, son périmètre et ses données sont conservés.",
      confirmText: `Passer ${label}`,
      cancelText: "Annuler",
      type: "is-warning",
      hasIcon: true,
      onCancel: () => resolve(false),
      onConfirm: () => {
        BackendService.backendPut(`/v1/admin/${account.id}/role`, { role }).then(
          () => {
            toast.open({ message: `${account.email} est maintenant ${label}`, type: "is-success" });
            resolve(true);
          },
          (error) => {
            toast.open({
              message: describeBackendError(error, "Le rôle n'a pas pu être changé"),
              type: "is-danger",
            });
            resolve(false);
          }
        );
      },
    });
  });
}

function escapeHtml(value: string): string {
  const div = document.createElement("div");
  div.textContent = value;
  return div.innerHTML;
}
