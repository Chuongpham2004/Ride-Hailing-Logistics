/**
 * Categorical series colours, in this fixed order (dataviz reference palette, light mode; the
 * adjacent pair is validated for colour-blind separation). A series keeps its slot whatever is
 * filtered. Slot 2 is under 3:1 on white, so every chart that uses it also offers its table view.
 */
export const SERIES = ['#257de0', '#f47230'] as const;
