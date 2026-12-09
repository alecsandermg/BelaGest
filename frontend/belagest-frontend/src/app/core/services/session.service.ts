import { Injectable } from '@angular/core';

const TOKEN_KEY = 'belagest.access_token';
const EXPIRES_AT_KEY = 'belagest.access_token_expires_at';

@Injectable({ providedIn: 'root' })
export class SessionService {
  /** expiresIn is in seconds, as returned by the API. */
  start(accessToken: string, expiresIn: number): void {
    sessionStorage.setItem(TOKEN_KEY, accessToken);
    sessionStorage.setItem(EXPIRES_AT_KEY, String(Date.now() + expiresIn * 1000));
  }

  getToken(): string | null {
    return this.isValid() ? sessionStorage.getItem(TOKEN_KEY) : null;
  }

  isValid(): boolean {
    const token = sessionStorage.getItem(TOKEN_KEY);
    const expiresAt = Number(sessionStorage.getItem(EXPIRES_AT_KEY));

    if (!token || !Number.isFinite(expiresAt) || Date.now() >= expiresAt) {
      this.clear();
      return false;
    }

    return true;
  }

  clear(): void {
    sessionStorage.removeItem(TOKEN_KEY);
    sessionStorage.removeItem(EXPIRES_AT_KEY);
  }
}
