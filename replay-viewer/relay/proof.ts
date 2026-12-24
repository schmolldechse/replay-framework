// How a server shows the relay that it has the shared token, without sending
// it: the relay asks with a random nonce, the server answers with an HMAC over
// it and the session it opens. A proof fits one connection and one session.
import { createHmac, randomBytes, timingSafeEqual } from "node:crypto";

const proof = (token: string, nonce: string, session: string): Buffer =>
	createHmac("sha256", token).update(`replay-relay/1|${nonce}|${session}`).digest();

export const newNonce = (): string => randomBytes(32).toString("base64url");

export const prove = (token: string, nonce: string, session: string): string =>
	proof(token, nonce, session).toString("base64url");

export function proves(token: string, nonce: string, session: string, given: string): boolean {
	const expected = proof(token, nonce, session);
	const bytes = Buffer.from(given, "base64url");
	return bytes.length === expected.length && timingSafeEqual(bytes, expected);
}
