import type { Role } from '@/shared/api/types';
import { config } from '@/shared/config';

export type Area = 'customer' | 'driver' | 'admin';

const AREAS: readonly Area[] = ['customer', 'driver', 'admin'];

const AREA_ROLES: Record<Area, Role[]> = {
  customer: ['CUSTOMER'],
  driver: ['DRIVER'],
  admin: ['REVIEWER', 'SUPPORT_STAFF', 'FINANCE_STAFF', 'ADMINISTRATOR'],
};

const AREA_HOME: Record<Area, string> = {
  customer: '/app',
  driver: '/driver',
  admin: '/admin',
};

/** Each area has its own sign-in page (customer, driver, staff portals). */
export const LOGIN_PATH: Record<Area, string> = {
  customer: '/login',
  driver: '/driver/login',
  admin: '/admin/login',
};

/**
 * The area this build of the web app serves. Each area is its own app on its own origin (port),
 * so each keeps its own localStorage and a reload can never pick up another actor's session
 * (`vite --mode customer|driver|admin`, see vite.config.ts). Read on every call so tests can stub it.
 */
export function appArea(): Area {
  const area = import.meta.env.VITE_APP_AREA;
  return AREAS.includes(area as Area) ? (area as Area) : 'customer';
}

/** Where an area's page lives: a path inside this app, or a full URL into another area's app. */
export function areaUrl(area: Area, path: string): string {
  return area === appArea() ? path : `${config.appUrls[area].replace(/\/$/, '')}${path}`;
}

/** The area a path belongs to, by its first segment; anything else is the customer's. */
export function areaOfPath(path: string | null | undefined): Area {
  if (path?.startsWith('/driver')) return 'driver';
  if (path?.startsWith('/admin')) return 'admin';
  return 'customer';
}

export function canEnter(area: Area, roles: readonly Role[]): boolean {
  return AREA_ROLES[area].some((role) => roles.includes(role));
}

/** The areas a signed-in user may use, in a fixed order. */
export function areasFor(roles: readonly Role[]): Area[] {
  return AREAS.filter((a) => canEnter(a, roles));
}

export function areaHome(area: Area): string {
  return AREA_HOME[area];
}

/**
 * Where a signed-in user lands in this app: its own area's home. An account for another area is
 * stopped there by RequireArea, which points to the right app. Navigation only: the server decides
 * what each role may do (403 / 404), whatever the UI shows.
 */
export function homeFor(roles: readonly Role[]): string {
  return canEnter(appArea(), roles) ? AREA_HOME[appArea()] : LOGIN_PATH[appArea()];
}
