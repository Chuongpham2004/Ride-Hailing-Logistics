import { afterEach, describe, expect, it, vi } from 'vitest';
import { appArea, areaUrl, canEnter, homeFor } from './areas';

afterEach(() => {
  vi.unstubAllEnvs();
});

describe('areas', () => {
  it('serves the area named by the build mode, the customer one by default', () => {
    expect(appArea()).toBe('customer');
    vi.stubEnv('VITE_APP_AREA', 'driver');
    expect(appArea()).toBe('driver');
    vi.stubEnv('VITE_APP_AREA', 'nonsense');
    expect(appArea()).toBe('customer');
  });

  it("lands only this app's own accounts in its area", () => {
    expect(homeFor(['CUSTOMER'])).toBe('/app');
    expect(homeFor(['DRIVER'])).toBe('/login');
    vi.stubEnv('VITE_APP_AREA', 'driver');
    expect(homeFor(['DRIVER'])).toBe('/driver');
    vi.stubEnv('VITE_APP_AREA', 'admin');
    expect(homeFor(['FINANCE_STAFF'])).toBe('/admin');
    expect(homeFor(['ADMINISTRATOR'])).toBe('/admin');
    expect(homeFor([])).toBe('/admin/login');
  });

  it("links into another actor's app by its own origin", () => {
    expect(areaUrl('customer', '/app')).toBe('/app');
    expect(areaUrl('driver', '/driver/login')).toBe('http://localhost:5174/driver/login');
    expect(areaUrl('admin', '/admin/login')).toBe('http://localhost:5175/admin/login');
  });

  it('lets staff roles into the admin area only', () => {
    expect(canEnter('admin', ['REVIEWER'])).toBe(true);
    expect(canEnter('customer', ['REVIEWER'])).toBe(false);
    expect(canEnter('driver', ['CUSTOMER'])).toBe(false);
  });
});
