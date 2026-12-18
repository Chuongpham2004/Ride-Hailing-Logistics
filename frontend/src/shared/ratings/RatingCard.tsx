import { useState } from 'react';
import { messageFor } from '@/shared/api/messages';
import { formatDateTime } from '@/shared/lib/format';
import { Button } from '@/shared/ui/Button';
import { MAX_COMMENT, useMyRating, useRate } from './ratings';
import { Stars } from './Stars';

const STAR_LABELS = ['Rất tệ', 'Tệ', 'Bình thường', 'Tốt', 'Tuyệt vời'];

/**
 * After a completed trip: rate the other side (1–5 stars and an optional comment), or see the
 * rating already given. Nothing shows once the window is over without a rating.
 *
 * @param other who is being rated, in "Đánh giá {other}"
 */
export function RatingCard({ tripId, other }: { tripId: string; other: string }) {
  const state = useMyRating(tripId);
  const rate = useRate(tripId);
  const [stars, setStars] = useState(0);
  const [comment, setComment] = useState('');
  const [problem, setProblem] = useState<string | null>(null);

  if (state.isPending || state.isError) return null;
  const { mine, canRate, rateBefore } = state.data;

  if (mine) {
    return (
      <section className="flex flex-col gap-1 rounded-xl border border-line p-4">
        <h2 className="m-0 text-base font-bold">Bạn đã đánh giá {other}</h2>
        <Stars value={mine.stars} />
        {mine.comment && <p className="m-0 text-[15px] text-ink-2">“{mine.comment}”</p>}
      </section>
    );
  }
  if (!canRate) return null;

  const submit = (event: React.FormEvent) => {
    event.preventDefault();
    if (stars === 0) return setProblem('Chọn số sao trước khi gửi.');
    setProblem(null);
    rate.mutate({ stars, comment: comment.trim() || undefined });
  };

  return (
    <form onSubmit={submit} noValidate className="flex flex-col gap-3 rounded-xl border border-line p-4">
      <fieldset className="m-0 flex flex-col gap-2 border-0 p-0">
        <legend className="mb-1 p-0 text-base font-bold">Đánh giá {other}</legend>
        <div className="flex gap-1" role="radiogroup" aria-label="Số sao">
          {STAR_LABELS.map((label, index) => {
            const value = index + 1;
            return (
              <label key={value} className="cursor-pointer" title={label}>
                <input
                  type="radio"
                  name={`stars-${tripId}`}
                  value={value}
                  checked={stars === value}
                  onChange={() => setStars(value)}
                  aria-label={`${value} sao, ${label}`}
                  className="peer sr-only"
                />
                <span
                  aria-hidden="true"
                  className={`block text-[34px] leading-none peer-focus-visible:outline-3 peer-focus-visible:outline-guide ${
                    value <= stars ? 'text-sign' : 'text-field'
                  }`}
                >
                  ★
                </span>
              </label>
            );
          })}
        </div>
        {stars > 0 && <span className="text-sm text-curb">{STAR_LABELS[stars - 1]}</span>}
      </fieldset>
      <label className="flex flex-col gap-1 text-sm text-curb">
        Nhận xét (không bắt buộc)
        <textarea
          value={comment}
          maxLength={MAX_COMMENT}
          rows={2}
          onChange={(e) => setComment(e.target.value)}
          className="rounded-[10px] border-[1.5px] border-field px-3.5 py-2.5 text-base text-asphalt"
        />
      </label>
      {(problem || rate.isError) && (
        <p role="alert" className="m-0 text-sm text-stop">
          {problem ?? messageFor(rate.error)}
        </p>
      )}
      <Button type="submit" variant="dark" busy={rate.isPending}>
        Gửi đánh giá
      </Button>
      {rateBefore && (
        <p className="m-0 text-xs text-curb">Có thể đánh giá đến {formatDateTime(rateBefore)}.</p>
      )}
    </form>
  );
}
