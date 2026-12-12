// Fonts of the replay dialogs besides the Minecraft font.
import { typeface } from "../kit/pack.ts";

// The identity next to the mark: Outfit Bold, the face of the viewer's headings and brand too.
// fonts/Outfit-Bold.ttf is the wght=700 instance of the variable font, cut to Latin (see README).
typeface({
  name: "brand",
  file: "fonts/Outfit-Bold.ttf",
  license: "fonts/Outfit-LICENSE.txt",
  size: 11,
  oversample: 8,
  shift: [0, -3],
});
