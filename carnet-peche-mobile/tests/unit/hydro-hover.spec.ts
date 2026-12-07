/*-
 * #%L
 * Carnet de pêche :: Mobile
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

import { attachHydroHover, deviceCanHover } from "@/components/common/maplibreStyle";
import { afterEach, describe, expect, it, vi } from "vitest";

function mockHoverCapability(canHover: boolean) {
  window.matchMedia = vi.fn().mockImplementation((query: string) => ({
    matches: query === "(hover: hover)" && canHover,
    media: query,
  })) as any;
}

function fakeMap() {
  return { on: vi.fn(), off: vi.fn() } as any;
}

describe("attachHydroHover (#379)", () => {
  const originalMatchMedia = window.matchMedia;

  afterEach(() => {
    window.matchMedia = originalMatchMedia;
  });

  it("ne branche pas l'infobulle sur un écran seulement tactile", () => {
    mockHoverCapability(false);
    const map = fakeMap();

    const detach = attachHydroHover(map);
    detach();

    expect(deviceCanHover()).toBe(false);
    expect(map.on).not.toHaveBeenCalled();
    expect(map.off).not.toHaveBeenCalled();
  });

  it("branche l'infobulle au survol avec une souris", () => {
    mockHoverCapability(true);
    const map = fakeMap();

    const detach = attachHydroHover(map);
    detach();

    expect(map.on).toHaveBeenCalledWith("mousemove", expect.any(Function));
    expect(map.off).toHaveBeenCalledWith("mousemove", expect.any(Function));
  });
});
