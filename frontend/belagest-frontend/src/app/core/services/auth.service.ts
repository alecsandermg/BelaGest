import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, tap } from 'rxjs';
import { API_BASE_URL } from '../config/api.config';
import { CadastroRequest, LoginRequest, LoginResponse } from '../models/auth.model';
import { SessionService } from './session.service';

@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly apiBaseUrl = inject(API_BASE_URL);
  private readonly session = inject(SessionService);

  /** Creates the account only: the API returns no token, so no session starts. */
  cadastrar(dados: CadastroRequest): Observable<unknown> {
    return this.http.post(`${this.apiBaseUrl}/api/usuarios`, dados);
  }

  login(credentials: LoginRequest): Observable<LoginResponse> {
    return this.http
      .post<LoginResponse>(`${this.apiBaseUrl}/api/auth/login`, credentials)
      .pipe(tap((response) => this.session.start(response.accessToken, response.expiresIn)));
  }
}
