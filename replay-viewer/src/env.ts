import { defineEnvVars } from "@sveltejs/kit/env";
import { storeUrl } from "#lib/server/store.ts";

export const variables = defineEnvVars({
  BYTEBIN_URL: {
    description: "Address of the bytebin store of encrypted reports, as this server reaches it. Empty leaves reports off.",
    schema: (value) => {
      if (!value) return undefined;
      const url = storeUrl(value);
      if (!url) throw new Error("BYTEBIN_URL must be an http or https address without credentials, query or fragment");
      return url;
    },
  },
});
