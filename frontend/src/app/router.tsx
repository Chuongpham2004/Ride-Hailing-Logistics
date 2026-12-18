import type { ComponentType } from 'react';
import { createBrowserRouter, type RouteObject } from 'react-router';
import type { Area } from '@/shared/auth/areas';
import { CustomerLayout } from './CustomerLayout';
import { NotFound } from './NotFound';
import { HomeRedirect, RequireArea } from './RequireArea';

/*
 * Three apps, one per actor, each built and served on its own port (vite.config.ts). This app
 * only holds the routes of its own area, lazy-loaded (frontend-design.md §3), plus the pages every
 * actor shares. Features export their pages as default.
 */
const page = (load: () => Promise<{ default: ComponentType }>) => async () => ({
  Component: (await load()).default,
});

const customerRoutes = (): RouteObject[] => [
  // The sign-in page sits outside the guarded routes so it opens while signed out.
  { path: '/login', lazy: page(() => import('@/features/auth/LoginPage')) },
  { path: '/register', lazy: page(() => import('@/features/auth/RegisterPage')) },
  {
    path: '/app',
    element: <RequireArea area="customer" />,
    children: [
      {
        element: <CustomerLayout />,
        children: [
          { index: true, lazy: page(() => import('@/features/customer/BookingPage')) },
          { path: 'quote/:quoteId', lazy: page(() => import('@/features/customer/QuotePage')) },
          { path: 'trips/:tripId', lazy: page(() => import('@/features/customer/TripPage')) },
          { path: 'trips/:tripId/receipt', lazy: page(() => import('@/features/customer/ReceiptPage')) },
          { path: 'activity', lazy: page(() => import('@/features/customer/ActivityPage')) },
          { path: 'activity/:tripId', lazy: page(() => import('@/features/customer/ActivityDetailPage')) },
          { path: 'account', lazy: page(() => import('@/features/customer/AccountPage')) },
        ],
      },
    ],
  },
];

const driverRoutes = (): RouteObject[] => [
  { path: '/driver/login', lazy: page(() => import('@/features/auth/DriverLoginPage')) },
  { path: '/register', lazy: page(() => import('@/features/auth/RegisterPage')) },
  {
    path: '/driver',
    element: <RequireArea area="driver" />,
    children: [
      {
        lazy: page(() => import('@/features/driver/DriverLayout')),
        children: [
          { path: 'onboarding', lazy: page(() => import('@/features/driver/OnboardingPage')) },
          { path: 'review', lazy: page(() => import('@/features/driver/ReviewPage')) },
          {
            lazy: page(() => import('@/features/driver/RequireApproved')),
            children: [
              { index: true, lazy: page(() => import('@/features/driver/DriverHomePage')) },
              { path: 'trips/:tripId', lazy: page(() => import('@/features/driver/DriverTripPage')) },
              { path: 'activity', lazy: page(() => import('@/features/driver/DriverActivityPage')) },
              { path: 'profile', lazy: page(() => import('@/features/driver/DriverProfilePage')) },
            ],
          },
        ],
      },
    ],
  },
];

const adminRoutes = (): RouteObject[] => [
  // Staff accounts are created by an administrator: no sign-up here.
  { path: '/admin/login', lazy: page(() => import('@/features/auth/AdminLoginPage')) },
  {
    path: '/admin',
    element: <RequireArea area="admin" />,
    children: [
      {
        lazy: page(() => import('@/features/admin/AdminLayout')),
        children: [
          { index: true, lazy: page(() => import('@/features/admin/AdminHomePage')) },
          // handle.section: AdminLayout shows the page only to roles that may use the section.
          {
            handle: { section: 'drivers' },
            children: [
              { path: 'drivers', lazy: page(() => import('@/features/admin/DriverQueuePage')) },
              { path: 'drivers/:driverId', lazy: page(() => import('@/features/admin/DriverReviewPage')) },
            ],
          },
          {
            handle: { section: 'trips' },
            children: [
              { path: 'trips', lazy: page(() => import('@/features/admin/TripSearchPage')) },
              { path: 'trips/:tripId', lazy: page(() => import('@/features/admin/TripDetailPage')) },
            ],
          },
          {
            handle: { section: 'payments' },
            children: [
              { path: 'payments', lazy: page(() => import('@/features/admin/PaymentsPage')) },
              { path: 'payments/:paymentId', lazy: page(() => import('@/features/admin/PaymentDetailPage')) },
            ],
          },
          {
            handle: { section: 'overview' },
            children: [{ path: 'overview', lazy: page(() => import('@/features/admin/DashboardPage')) }],
          },
          {
            handle: { section: 'cod' },
            children: [{ path: 'cod', lazy: page(() => import('@/features/admin/CodPage')) }],
          },
          {
            handle: { section: 'ratings' },
            children: [{ path: 'ratings', lazy: page(() => import('@/features/admin/RatingsPage')) }],
          },
          {
            handle: { section: 'pricing' },
            children: [{ path: 'pricing', lazy: page(() => import('@/features/admin/PricingPage')) }],
          },
          {
            handle: { section: 'users' },
            children: [
              { path: 'users', lazy: page(() => import('@/features/admin/UsersPage')) },
              { path: 'users/:userId', lazy: page(() => import('@/features/admin/UserDetailPage')) },
            ],
          },
        ],
      },
    ],
  },
];

/** This app's own routes plus the pages every actor shares. */
function withSharedRoutes(own: RouteObject[]): RouteObject[] {
  return [
    { path: '/', element: <HomeRedirect /> },
    ...own,
    { path: '/forgot-password', lazy: page(() => import('@/features/auth/ForgotPasswordPage')) },
    { path: '/verify/:channel', lazy: page(() => import('@/features/auth/VerifyPage')) },
    { path: '*', element: <NotFound /> },
  ];
}

export function routesFor(area: Area): RouteObject[] {
  const own = { customer: customerRoutes, driver: driverRoutes, admin: adminRoutes }[area];
  return withSharedRoutes(own());
}

/*
 * Compared with the value Vite writes in at build time (VITE_APP_AREA from .env.<mode>), so each
 * build keeps only its own area's pages: the driver app does not even ship the admin screens.
 */
function ownRoutes(): RouteObject[] {
  if (import.meta.env.VITE_APP_AREA === 'driver') return driverRoutes();
  if (import.meta.env.VITE_APP_AREA === 'admin') return adminRoutes();
  return customerRoutes();
}

export const router = createBrowserRouter(withSharedRoutes(ownRoutes()));
