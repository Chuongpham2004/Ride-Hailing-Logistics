import { http } from 'msw';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { tokens } from '@/shared/api/tokens';
import { apiUrl, fail, ok, server } from '@/test/server';
import { resumeSession, useSession } from './session';

const pair = {
  tokenType: 'Bearer' as const,
  accessToken: 'access-2',
  expiresIn: 900,
  refreshToken: 'refresh-2',
  refreshExpiresIn: 2_592_000,
};

beforeEach(() => {
  vi.useFakeTimers({ shouldAdvanceTime: true, advanceTimeDelta: 200 });
  // As after a page load: only the refresh token is left, the access token is expired.
  tokens.store({ ...pair, accessToken: 'access-1', refreshToken: 'refresh-1', expiresIn: 0 });
  useSession.setState({ status: 'loading', user: null });
});

afterEach(() => {
  vi.useRealTimers();
  tokens.clear();
});

describe('resumeSession', () => {
  it('asks again when the server is busy, as after many quick reloads', async () => {
    let calls = 0;
    server.use(
      http.post(apiUrl('/api/v1/auth/refresh'), () =>
        ++calls < 3 ? fail(429, 'RATE_LIMIT_EXCEEDED') : ok(pair),
      ),
      http.get(apiUrl('/api/v1/users/me'), () => ok({ id: 'u1', roles: ['CUSTOMER'] })),
    );

    await resumeSession();

    expect(calls).toBe(3);
    expect(useSession.getState()).toMatchObject({ status: 'authenticated', user: { id: 'u1' } });
  });

  it('gives up at once when the refresh token is refused', async () => {
    let calls = 0;
    server.use(
      http.post(apiUrl('/api/v1/auth/refresh'), () => {
        calls++;
        return fail(401, 'AUTHENTICATION_REQUIRED');
      }),
      http.get(apiUrl('/api/v1/users/me'), () => fail(401, 'AUTHENTICATION_REQUIRED')),
    );

    await resumeSession();

    expect(calls).toBe(1);
    expect(useSession.getState().status).toBe('anonymous');
    expect(tokens.refreshToken()).toBeNull();
  });

  it('shows the login page but keeps the token when the server stays down', async () => {
    server.use(http.post(apiUrl('/api/v1/auth/refresh'), () => fail(503, 'DEPENDENCY_UNAVAILABLE')));

    await resumeSession();

    expect(useSession.getState().status).toBe('anonymous');
    expect(tokens.refreshToken()).toBe('refresh-1');
  });
});
