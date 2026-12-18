import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http } from 'msw';
import { createMemoryRouter, RouterProvider } from 'react-router';
import { beforeEach, describe, expect, it } from 'vitest';
import { tokens } from '@/shared/api/tokens';
import { useSession } from '@/shared/auth/session';
import { apiUrl, ok, server } from '@/test/server';
import { RequireArea } from './RequireArea';
import { routesFor } from './router';

function renderCustomerArea() {
  const router = createMemoryRouter(
    [
      { path: '/login', element: <p>Trang đăng nhập</p> },
      {
        path: '/app',
        element: <RequireArea area="customer" />,
        children: [{ index: true, element: <p>Đặt xe</p> }],
      },
    ],
    { initialEntries: ['/app'] },
  );
  render(<RouterProvider router={router} />);
}

const signedInAs = (roles: string[]) =>
  useSession.setState({
    status: 'authenticated',
    user: {
      id: 'u1',
      fullName: 'A',
      roles,
      status: 'ACTIVE',
      emailVerified: true,
      phoneVerified: true,
    } as never,
  });

beforeEach(() => {
  tokens.clear();
  useSession.setState({ status: 'anonymous', user: null });
});

describe('RequireArea', () => {
  it("lets this app's own account in", () => {
    signedInAs(['CUSTOMER']);
    renderCustomerArea();
    expect(screen.getByText('Đặt xe')).toBeInTheDocument();
  });

  it("stops another actor's account instead of opening its area, and signs it out", async () => {
    server.use(http.post(apiUrl('/api/v1/auth/logout'), () => ok(null)));
    tokens.store({
      tokenType: 'Bearer',
      accessToken: 'a',
      expiresIn: 900,
      refreshToken: 'r',
      refreshExpiresIn: 1000,
    });
    signedInAs(['DRIVER']);
    renderCustomerArea();
    expect(screen.getByRole('heading', { name: 'Sai ứng dụng' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'ứng dụng tài xế' })).toHaveAttribute(
      'href',
      'http://localhost:5174/driver/login',
    );
    await userEvent.click(screen.getByRole('button', { name: 'Đăng xuất' }));
    await waitFor(() => expect(screen.getByText('Trang đăng nhập')).toBeInTheDocument());
  });
});

describe('routesFor', () => {
  const paths = (area: 'customer' | 'driver' | 'admin') => routesFor(area).map((route) => route.path);

  it("holds only the app's own area, so no other actor's page exists on its port", () => {
    expect(paths('customer')).toEqual(expect.arrayContaining(['/login', '/register', '/app']));
    expect(paths('customer')).not.toEqual(expect.arrayContaining(['/driver']));
    expect(paths('customer')).not.toContain('/admin');
    expect(paths('driver')).toContain('/driver');
    expect(paths('driver')).not.toContain('/app');
    expect(paths('admin')).toContain('/admin');
    expect(paths('admin')).not.toContain('/register');
  });
});
