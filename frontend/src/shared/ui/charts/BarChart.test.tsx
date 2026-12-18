import { fireEvent, render, screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it } from 'vitest';
import { BarChart } from './BarChart';

const DATA = [
  { key: 'a', label: '17/12', title: 'T5 17/12', values: [3, 1] },
  { key: 'b', label: '18/12', title: 'T6 18/12', values: [0, 2] },
];
const SERIES = [
  { name: 'Chở khách', color: '#257de0' },
  { name: 'Giao hàng', color: '#f47230' },
];

describe('BarChart', () => {
  it('names each column, shows its values on hover and as a table', async () => {
    render(<BarChart title="Chuyến mỗi ngày" data={DATA} series={SERIES} format={String} />);

    expect(screen.getByRole('img', { name: 'Chuyến mỗi ngày' })).toBeInTheDocument();
    // A legend for two series.
    expect(screen.getByText('Chở khách')).toBeInTheDocument();
    const column = screen.getByLabelText('T5 17/12: Chở khách 3, Giao hàng 1');
    fireEvent.mouseEnter(column);
    expect(within(screen.getByRole('status')).getByText('4')).toBeInTheDocument();

    await userEvent.click(screen.getByRole('button', { name: 'Xem bảng' }));
    const rows = within(screen.getByRole('table')).getAllByRole('row');
    expect(rows.map((row) => row.textContent)).toEqual([
      'MốcChở kháchGiao hàngTổng',
      'T5 17/12314',
      'T6 18/12022',
    ]);
  });
});
