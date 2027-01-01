import type { CSSProperties } from 'react';

/** Hands a color to the styles, which mix the tints from it (phone.css). */
export const withColor = (color: string) => ({ '--color': color }) as CSSProperties;
