// Fonts of the replay dialogs besides the Minecraft font.
import { typeface } from "../kit/pack.ts";

// The identity next to the mark: Inter Bold, the closest free match to the viewer's system-ui.
typeface({
  name: "brand",
  file: "fonts/Inter-Bold.ttf",
  license: "fonts/Inter-LICENSE.txt",
  size: 11,
  oversample: 8,
  shift: [0, -3],
});
