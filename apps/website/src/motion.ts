import { useEffect, useState, type RefObject } from 'react';

export const still = () => matchMedia('(prefers-reduced-motion: reduce)').matches;

/** Whether the element has come into view, once. */
export function useSeen(ref: RefObject<Element | null>, threshold = .35) {
  const [seen, setSeen] = useState(false);
  useEffect(() => {
    if (!ref.current || seen) return;
    const observer = new IntersectionObserver(([entry]) => { if (entry.isIntersecting) setSeen(true); }, {threshold});
    observer.observe(ref.current);
    return () => observer.disconnect();
  }, [ref, seen, threshold]);
  return seen;
}
