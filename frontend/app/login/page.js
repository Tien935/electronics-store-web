'use client';

import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState } from 'react';

const validateEmail = (value) => {
  const trimmed = value.trim();
  if (!trimmed) return 'Vui lòng nhập email.';
  if (trimmed.length > 191 || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmed)) {
    return 'Email không đúng định dạng.';
  }
  return '';
};

const validatePassword = (value) =>
    value.trim() ? '' : 'Vui lòng nhập mật khẩu.';

export default function LoginPage() {
  const router = useRouter();
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [fieldErrors, setFieldErrors] = useState({ email: '', password: '' });
  const [alertMsg, setAlertMsg] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);

  const apiBaseUrl = process.env.NEXT_PUBLIC_API_BASE_URL || 'http://localhost:8080';

  const handleLogin = async (e) => {
    e.preventDefault();
    if (isSubmitting) return;
    setAlertMsg('');
    const errors = {
      email: validateEmail(email),
      password: validatePassword(password),
    };
    setFieldErrors(errors);
    if (errors.email || errors.password) {
      return;
    }

    setIsSubmitting(true);
    try {
      const response = await fetch(`${apiBaseUrl}/api/auth/login`, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
        },
        body: JSON.stringify({
          email: email.trim(),
          password,
        }),
      });

      const data = await response.json().catch(() => null);

      if (!response.ok) {
        setAlertMsg(typeof data?.message === 'string' ? data.message : 'Đăng nhập không thành công.');
        return;
      }
      if (!data?.accessToken || !data?.user) {
        setAlertMsg('Phản hồi đăng nhập không hợp lệ. Vui lòng thử lại.');
        return;
      }

      localStorage.removeItem('adminUser');
      localStorage.setItem('accessToken', data.accessToken);
      localStorage.setItem('currentUser', JSON.stringify(data.user));
      window.dispatchEvent(new Event('auth-changed'));

      const roles = Array.isArray(data.user?.roles) ? data.user.roles : [];
      const isAdmin = data.user?.role === 'ADMIN' || roles.includes('ADMIN');
      const isStaff = data.user?.role === 'STAFF' || roles.includes('STAFF');
      if (isAdmin) {
        router.replace('/admin');
      } else if (isStaff) {
        router.replace('/staff/orders');
      } else {
        router.replace('/');
      }
    } catch {
      setAlertMsg('Không thể kết nối máy chủ. Vui lòng kiểm tra kết nối và thử lại.');
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
      <div className="min-vh-100 d-flex align-items-center justify-content-center bg-light py-5">
        <div className="card shadow-lg border-0" style={{ maxWidth: '460px', width: '100%', borderRadius: '16px' }}>
          <div
              className="card-header text-white text-center py-4 rounded-top-4"
              style={{ backgroundColor: '#d70018' }}
          >
            <Link href="/" className="text-decoration-none">
              <h4 className="fw-bold text-white mb-1">
                <i className="bi bi-phone-flip me-2 text-warning"></i>TECH-MART
              </h4>
            </Link>
            <span className="small text-white-50">Đăng nhập tài khoản thành viên hệ thống</span>
          </div>

          <div className="card-body p-4 p-md-5">
            <h5 className="fw-bold text-center mb-4 text-dark">Đăng Nhập</h5>

            {alertMsg && (
                <div className="alert alert-danger alert-dismissible fade show small" role="alert">
                  <i className="bi bi-exclamation-triangle-fill me-2"></i>
                  {alertMsg}
                </div>
            )}

            <form noValidate onSubmit={handleLogin}>
              <div className="mb-3">
                <label className="form-label fw-semibold small text-muted" htmlFor="login-email">Email đăng nhập</label>
                <div className="input-group">
                <span className="input-group-text bg-white">
                  <i className="bi bi-envelope"></i>
                </span>
                  <input
                      id="login-email"
                      type="email"
                      className={`form-control${fieldErrors.email ? ' is-invalid' : ''}`}
                      placeholder="name@example.com"
                      required
                      maxLength={191}
                      autoComplete="username"
                      aria-invalid={Boolean(fieldErrors.email)}
                      aria-describedby={fieldErrors.email ? 'login-email-error' : undefined}
                      value={email}
                      onChange={(e) => {
                        const value = e.target.value;
                        setEmail(value);
                        if (fieldErrors.email) setFieldErrors((previous) => ({ ...previous, email: validateEmail(value) }));
                      }}
                      onBlur={() => setFieldErrors((previous) => ({ ...previous, email: validateEmail(email) }))}
                  />
                  {fieldErrors.email && <div id="login-email-error" className="invalid-feedback">{fieldErrors.email}</div>}
                </div>
              </div>

              <div className="mb-3">
                <div className="d-flex justify-content-between">
                  <label className="form-label fw-semibold small text-muted" htmlFor="login-password">Mật khẩu</label>
                  <a href="#" className="small text-decoration-none">Quên mật khẩu?</a>
                </div>
                <div className="input-group">
                <span className="input-group-text bg-white">
                  <i className="bi bi-lock"></i>
                </span>
                  <input
                      id="login-password"
                      type="password"
                      className={`form-control${fieldErrors.password ? ' is-invalid' : ''}`}
                      placeholder="Nhập mật khẩu..."
                      required
                      autoComplete="current-password"
                      aria-invalid={Boolean(fieldErrors.password)}
                      aria-describedby={fieldErrors.password ? 'login-password-error' : undefined}
                      value={password}
                      onChange={(e) => {
                        const value = e.target.value;
                        setPassword(value);
                        if (fieldErrors.password) setFieldErrors((previous) => ({ ...previous, password: validatePassword(value) }));
                      }}
                      onBlur={() => setFieldErrors((previous) => ({ ...previous, password: validatePassword(password) }))}
                  />
                  {fieldErrors.password && <div id="login-password-error" className="invalid-feedback">{fieldErrors.password}</div>}
                </div>
              </div>

              <div className="mb-4 form-check">
                <input type="checkbox" className="form-check-input" id="rememberMe" defaultChecked />
                <label className="form-check-label small text-muted" htmlFor="rememberMe">Ghi nhớ đăng nhập</label>
              </div>

              <button
                  type="submit"
                  className="btn btn-primary w-100 py-2 fw-bold shadow-sm"
                  disabled={isSubmitting}
              >
                {isSubmitting ? (
                    <>
                    <span
                        className="spinner-border spinner-border-sm me-2"
                        aria-hidden="true"
                    ></span>
                      Đang đăng nhập...
                    </>
                ) : (
                    <>
                      <i className="bi bi-box-arrow-in-right me-1"></i>
                      Đăng Nhập
                    </>
                )}
              </button>
            </form>

            {/* Chưa có tài khoản -> Sang Đăng ký */}
            <div className="text-center mt-4 pt-3 border-top">
              <span className="small text-muted">Chưa có tài khoản? </span>
              <Link href="/register" className="small fw-bold text-primary text-decoration-none">
                Đăng ký ngay
              </Link>
            </div>
          </div>

          <div className="card-footer bg-light text-center py-3 rounded-bottom-4">
            <Link href="/" className="small text-decoration-none text-secondary">
              &larr; Về trang chủ mua hàng
            </Link>
          </div>
        </div>
      </div>
  );
}