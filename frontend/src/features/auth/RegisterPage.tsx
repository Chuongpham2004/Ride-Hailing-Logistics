import { zodResolver } from '@hookform/resolvers/zod';
import { useState } from 'react';
import { useForm } from 'react-hook-form';
import { Link, Navigate, useNavigate } from 'react-router';
import { z } from 'zod/mini';
import { ApiError } from '@/shared/api/ApiError';
import { messageFor } from '@/shared/api/messages';
import { appArea, homeFor, LOGIN_PATH, type Area } from '@/shared/auth/areas';
import { register as signUp, useSession } from '@/shared/auth/session';
import { AreaLink } from '@/shared/ui/AreaLink';
import { Button } from '@/shared/ui/Button';
import { RevealBackdrop } from '@/shared/ui/RevealBackdrop';
import { Splash } from '@/shared/ui/Splash';

/** Same rules as user-service Identifiers / AuthService, so most mistakes are caught before sending. */
const VN_PHONE = /^(0[35789]\d{8}|\+[1-9]\d{7,14})$/;
const EMAIL = /^[^@\s]{1,64}@[^@\s]+\.[^@\s]{2,}$/;
const utf8Bytes = (text: string) => new TextEncoder().encode(text).length;

const schema = z
  .object({
    role: z.enum(['CUSTOMER', 'DRIVER']),
    fullName: z
      .string()
      .check(z.trim(), z.minLength(1, 'Nhập họ tên.'), z.maxLength(120, 'Họ tên tối đa 120 ký tự.')),
    email: z.string().check(
      z.trim(),
      z.maxLength(254),
      z.refine((v) => v === '' || EMAIL.test(v), 'Email chưa đúng định dạng.'),
    ),
    phone: z
      .pipe(
        z.string(),
        z.transform((v) => v.replace(/[\s.()-]/g, '')),
      )
      .check(z.refine((v) => v === '' || VN_PHONE.test(v), 'Số điện thoại chưa đúng (ví dụ 0912345678).')),
    password: z.string().check(
      z.minLength(8, 'Mật khẩu cần ít nhất 8 ký tự.'),
      z.refine((v) => utf8Bytes(v) <= 72, 'Mật khẩu quá dài.'),
    ),
    confirm: z.string(),
  })
  .check(
    z.refine((v) => v.email !== '' || v.phone !== '', {
      path: ['email'],
      error: 'Nhập email hoặc số điện thoại (ít nhất một).',
    }),
    z.refine((v) => v.password === v.confirm, {
      path: ['confirm'],
      error: 'Hai lần nhập mật khẩu chưa khớp.',
    }),
    z.refine((v) => v.password.toLowerCase() !== v.email.toLowerCase() && v.password !== v.phone, {
      path: ['password'],
      error: 'Mật khẩu không được trùng email hoặc số điện thoại.',
    }),
  );

type FormIn = z.input<typeof schema>;
type FormOut = z.output<typeof schema>;

type SelfServiceRole = 'CUSTOMER' | 'DRIVER';

/** Each app signs up its own actor only; the other one is a link into the other app. */
const SIGN_UP: Record<
  SelfServiceRole,
  { title: string; note: string; other: { prompt: string; label: string } }
> = {
  CUSTOMER: {
    title: 'Tạo tài khoản',
    note: 'Tài khoản khách hàng: đặt xe, gửi hàng.',
    other: { prompt: 'Muốn chạy xe cùng RHL?', label: 'Đăng ký tài xế' },
  },
  DRIVER: {
    title: 'Tạo tài khoản tài xế',
    note: 'Tài khoản tài xế: hoàn thiện hồ sơ rồi chờ duyệt.',
    other: { prompt: 'Muốn đặt xe?', label: 'Đăng ký khách hàng' },
  },
};

const FIELD =
  'h-12 rounded-[10px] border-[1.5px] border-field px-3.5 text-base text-asphalt aria-invalid:border-stop';

/** Server answers worth their own wording on this screen. */
function failureText(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.code === 'CONFLICT')
      return 'Email hoặc số điện thoại này đã có tài khoản. Đăng nhập thay vì đăng ký.';
    if (error.code === 'BUSINESS_RULE_VIOLATION')
      return 'Mật khẩu quá yếu hoặc thông tin chưa hợp lệ, thử mật khẩu khác.';
  }
  return messageFor(error);
}

/** /register: signs up this app's actor; a new driver goes straight to onboarding. */
export default function RegisterPage() {
  const { status, user } = useSession();
  const navigate = useNavigate();
  // The customer app signs up customers, the driver app drivers (the staff app has no sign-up).
  const role: SelfServiceRole = appArea() === 'driver' ? 'DRIVER' : 'CUSTOMER';
  const otherArea: Area = role === 'DRIVER' ? 'customer' : 'driver';
  const copy = SIGN_UP[role];
  const [failure, setFailure] = useState<string | null>(null);
  const [conflict, setConflict] = useState(false);
  const {
    register,
    handleSubmit,
    formState: { errors, isSubmitting },
  } = useForm<FormIn, unknown, FormOut>({
    resolver: zodResolver(schema),
    defaultValues: {
      role,
      fullName: '',
      email: '',
      phone: '',
      password: '',
      confirm: '',
    },
  });
  const loginPath = LOGIN_PATH[role === 'DRIVER' ? 'driver' : 'customer'];

  if (status === 'loading') return <Splash />;
  if (user) return <Navigate to={homeFor(user.roles)} replace />;

  const onSubmit = handleSubmit(async (form) => {
    setFailure(null);
    setConflict(false);
    try {
      const signedIn = await signUp({
        role: form.role,
        fullName: form.fullName,
        email: form.email || undefined,
        phone: form.phone || undefined,
        password: form.password,
      });
      navigate(homeFor(signedIn.roles), { replace: true });
    } catch (error) {
      setConflict(error instanceof ApiError && error.code === 'CONFLICT');
      setFailure(failureText(error));
    }
  });

  const fieldError = (name: keyof FormIn) =>
    errors[name] && (
      <span id={`${name}-error`} className="text-sm text-stop">
        {errors[name]?.message}
      </span>
    );
  const aria = (name: keyof FormIn) => ({
    'aria-invalid': errors[name] ? true : undefined,
    'aria-describedby': errors[name] ? `${name}-error` : undefined,
  });

  return (
    <div className="flex min-h-dvh items-center justify-center bg-concrete px-4 py-10">
      <RevealBackdrop />
      <div className="relative flex w-full max-w-[420px] flex-col gap-6 rounded-sheet bg-white px-6 py-8 shadow-[0_2px_12px_rgba(43,46,51,0.1)]">
        <header className="flex flex-col gap-2">
          <h1 className="m-0 text-[28px] leading-tight font-bold">{copy.title}</h1>
          <p className="m-0 text-ink-2">{copy.note}</p>
          <p className="m-0 text-ink-2">
            Đã có tài khoản? <Link to={loginPath}>Đăng nhập</Link>
          </p>
        </header>

        <form onSubmit={onSubmit} noValidate className="flex flex-col gap-4">
          <label className="flex flex-col gap-1 text-sm text-curb">
            Họ và tên
            <input
              type="text"
              autoComplete="name"
              className={FIELD}
              {...aria('fullName')}
              {...register('fullName')}
            />
            {fieldError('fullName')}
          </label>
          <label className="flex flex-col gap-1 text-sm text-curb">
            Email
            <input
              type="email"
              autoComplete="email"
              inputMode="email"
              className={FIELD}
              {...aria('email')}
              {...register('email')}
            />
            {fieldError('email')}
          </label>
          <label className="flex flex-col gap-1 text-sm text-curb">
            Số điện thoại
            <input
              type="tel"
              autoComplete="tel"
              inputMode="tel"
              className={FIELD}
              {...aria('phone')}
              {...register('phone')}
            />
            {fieldError('phone')}
          </label>
          <p className="m-0 -mt-2 text-sm text-curb">
            Cần ít nhất một trong hai để đăng nhập và nhận mã xác minh.
          </p>
          <label className="flex flex-col gap-1 text-sm text-curb">
            Mật khẩu
            <input
              type="password"
              autoComplete="new-password"
              className={FIELD}
              {...aria('password')}
              {...register('password')}
            />
            {fieldError('password')}
          </label>
          <label className="flex flex-col gap-1 text-sm text-curb">
            Nhập lại mật khẩu
            <input
              type="password"
              autoComplete="new-password"
              className={FIELD}
              {...aria('confirm')}
              {...register('confirm')}
            />
            {fieldError('confirm')}
          </label>

          {failure && (
            <p role="alert" className="m-0 rounded-[10px] bg-stop-tint px-3.5 py-3 text-[15px] text-asphalt">
              {failure} {conflict && <Link to={loginPath}>Đến trang đăng nhập</Link>}
            </p>
          )}

          <Button type="submit" busy={isSubmitting}>
            Đăng ký
          </Button>
        </form>
        <p className="m-0 text-center text-[15px] text-ink-2">
          {copy.other.prompt}{' '}
          <AreaLink area={otherArea} to="/register">
            {copy.other.label}
          </AreaLink>
        </p>
      </div>
    </div>
  );
}
