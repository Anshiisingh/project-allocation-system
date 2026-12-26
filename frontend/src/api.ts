import type { Me } from "./types";

// Kept in memory only: a reload signs you out, and nothing is left on a shared computer.
let credentials: string | null = null;

function encode(email: string, password: string) {
  return btoa(String.fromCharCode(...new TextEncoder().encode(`${email}:${password}`)));
}

export async function signIn(email: string, password: string): Promise<Me> {
  credentials = encode(email, password);
  return get<Me>("/me");
}

/** The new password replaces the old one here too, because every request carries it. */
export async function changePassword(email: string, current: string, next: string) {
  await put("/me/password", { current, next });
  credentials = encode(email, next);
}

export function signOut() {
  credentials = null;
}

async function send(method: string, path: string, body?: unknown): Promise<Response> {
  const isForm = body instanceof FormData;
  const response = await fetch("/api" + path, {
    method,
    headers: {
      Authorization: "Basic " + credentials,
      // The browser sets the type of a form itself, because it has to add the boundary.
      ...(body !== undefined && !isForm ? { "Content-Type": "application/json" } : {}),
    },
    body: body === undefined ? undefined : isForm ? body : JSON.stringify(body),
  });
  if (!response.ok) throw new Error(await reason(response));
  return response;
}

async function reason(response: Response): Promise<string> {
  if (response.status === 401) return "Wrong email or password";
  if (response.status === 413) return "The file is larger than 10 MB";
  try {
    const problem = await response.json();
    if (problem.detail) return problem.detail;
  } catch {
    // Not JSON, for example from a proxy in between.
  }
  return `Request failed (${response.status})`;
}

async function json<T>(method: string, path: string, body?: unknown): Promise<T> {
  const text = await (await send(method, path, body)).text();
  return (text ? JSON.parse(text) : null) as T;
}

export const get = <T>(path: string) => json<T>("GET", path);
export const post = <T = null>(path: string, body?: unknown) => json<T>("POST", path, body);
export const put = <T = null>(path: string, body: unknown) => json<T>("PUT", path, body);

/** A plain link cannot carry the sign-in, so the file is fetched and then handed to the browser. */
export async function download(path: string, name: string) {
  const url = URL.createObjectURL(await (await send("GET", path)).blob());
  const link = document.createElement("a");
  link.href = url;
  link.download = name;
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}
