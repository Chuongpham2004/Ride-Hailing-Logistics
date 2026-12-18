import type { ReactNode } from 'react';
import { Link } from 'react-router';
import { appArea, areaUrl, type Area } from '@/shared/auth/areas';

/**
 * A link to a page of some area: a router link inside this app, a plain link into another
 * actor's app (another port), whose session is separate and so starts at its own sign-in page.
 */
export function AreaLink({
  area,
  to,
  className,
  children,
}: {
  area: Area;
  to: string;
  className?: string;
  children: ReactNode;
}) {
  if (area === appArea()) {
    return (
      <Link to={to} className={className}>
        {children}
      </Link>
    );
  }
  return (
    <a href={areaUrl(area, to)} className={className}>
      {children}
    </a>
  );
}
