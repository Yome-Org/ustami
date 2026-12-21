import React from 'react';

export function MetricCard({label, value}: {label: string; value: string | number}) {
  return <article className="metric-card"><span>{label}</span><strong>{value}</strong></article>;
}
