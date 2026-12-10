/**
 * Bouton d'une ligne d'un tableau Referential (#376), à côté de la suppression.
 * `run` renvoie true si la ligne a changé : le tableau est alors rechargé.
 */
export interface RowAction {
  label: string;
  icon: string;
  visible: (row: any) => boolean;
  run: (row: any) => Promise<boolean>;
}
