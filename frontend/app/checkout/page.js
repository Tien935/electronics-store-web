'use client';

import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect, useMemo, useRef, useState } from 'react';
import { getDistrictsByProvinceCode, getProvinces, getWardsByDistrictCode } from 'vn-local-divisions/legacy';
import SearchableAddressSelect from '../../components/SearchableAddressSelect';
import StoreHeader from '../../components/StoreHeader';
import StoreFooter from '../../components/StoreFooter';
import { readCart, removeFromCart } from '../lib/cart';
import { loadCustomerAddress, saveCustomerAddress } from '../lib/customer-address';

const API_BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || 'http://localhost:8080';

const formatPrice = (price) => new Intl.NumberFormat('vi-VN').format(price) + '₫';
const formatVoucherDate = (value) => {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? '—' : new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' }).format(date);
};
const calculateVoucherDiscount = (voucher, amount) => {
  if (!voucher || amount < voucher.min_order_amount) return 0;
  let discount = voucher.discount_type === 'PERCENTAGE' ? amount * voucher.discount_value / 100 : voucher.discount_value;
  if (voucher.max_discount_amount != null) discount = Math.min(discount, voucher.max_discount_amount);
  return Math.min(Math.round(discount), amount);
};
const emptyAddress = { provinceCode: '', districtCode: '', wardCode: '', street: '' };

function CheckoutPageContent() {
  const router = useRouter();
  const [items, setItems] = useState([]);
  const [selectedKeys, setSelectedKeys] = useState([]);
  const [user, setUser] = useState(null);
  const [recipientName, setRecipientName] = useState('');
  const [recipientPhone, setRecipientPhone] = useState('');
  const [recipientEmail, setRecipientEmail] = useState('');
  const [address, setAddress] = useState(emptyAddress);
  const [note, setNote] = useState('');
  const [voucherCode, setVoucherCode] = useState('');
  const [showVoucherModal, setShowVoucherModal] = useState(false);
  const [draftVoucher, setDraftVoucher] = useState(null);
  const [voucherInput, setVoucherInput] = useState('');
  const [voucherError, setVoucherError] = useState('');
  const [showAllVouchers, setShowAllVouchers] = useState(false);
  const [vouchers, setVouchers] = useState([]);
  const [voucherLoading, setVoucherLoading] = useState(true);
  const [voucherLoadError, setVoucherLoadError] = useState('');
  const [error, setError] = useState('');
  const [ready, setReady] = useState(false);
  const [isSubmitting, setIsSubmitting] = useState(false);
  const submittingRef = useRef(false);

  useEffect(() => {
    const cartItems = readCart();
    let draft = null;
    try { draft = JSON.parse(sessionStorage.getItem('techmart-checkout-draft') || 'null'); } catch { /* Fall back to all cart items. */ }
    const rawUser = localStorage.getItem('currentUser') || localStorage.getItem('adminUser');
    let currentUser = null;
    try { currentUser = rawUser ? JSON.parse(rawUser) : null; } catch { currentUser = null; }
    if (!currentUser || !localStorage.getItem('accessToken')) { router.replace('/login'); return; }

    const keys = Array.isArray(draft?.selectedKeys) ? draft.selectedKeys : cartItems.map((item) => item.key);
    setUser(currentUser);
    setRecipientName(currentUser.full_name || currentUser.fullName || currentUser.name || '');
    setRecipientPhone(currentUser.phone || '');
    setRecipientEmail(currentUser.email || '');
    setItems(cartItems);
    setSelectedKeys(keys.filter((key) => cartItems.some((item) => item.key === key)));
    setVoucherCode(draft?.voucherCode || '');

    const savedAddress = loadCustomerAddress(currentUser);
    const province = savedAddress && getProvinces().find((item) => item.code === savedAddress.provinceCode || item.name === savedAddress.province || item.shortName === savedAddress.province);
    const district = province && getDistrictsByProvinceCode(province.code).find((item) => item.code === savedAddress.districtCode || item.name === savedAddress.district || item.shortName === savedAddress.district);
    const ward = district && getWardsByDistrictCode(district.code).find((item) => item.code === savedAddress.wardCode || item.name === savedAddress.ward || item.shortName === savedAddress.ward);
    if (savedAddress?.recipient) setRecipientName(savedAddress.recipient);
    if (savedAddress?.phone) setRecipientPhone(savedAddress.phone);
    setAddress({
      provinceCode: savedAddress?.provinceCode || province?.code || '',
      districtCode: savedAddress?.districtCode || district?.code || '',
      wardCode: savedAddress?.wardCode || ward?.code || '',
      street: savedAddress?.street || '',
    });
    setReady(true);
  }, [router]);

  useEffect(() => {
    const controller = new AbortController();
    const loadVouchers = async () => {
      try {
        const response = await fetch(`${API_BASE_URL}/api/vouchers`, { signal: controller.signal });
        if (!response.ok) throw new Error('Không thể tải mã giảm giá.');
        const result = await response.json();
        if (!Array.isArray(result.data)) throw new Error('Dữ liệu mã giảm giá không hợp lệ.');
        setVouchers(result.data.map((voucher) => ({
          ...voucher,
          discount_type: voucher.discountType,
          discount_value: Number(voucher.discountValue),
          min_order_amount: Number(voucher.minOrderAmount),
          max_discount_amount: voucher.maxDiscountAmount == null ? null : Number(voucher.maxDiscountAmount),
          used_count: Number(voucher.usedCount),
          usage_limit: Number(voucher.usageLimit),
          start_date: voucher.startDate,
          end_date: voucher.endDate,
        })));
      } catch (cause) {
        if (cause.name !== 'AbortError') setVoucherLoadError(cause.message || 'Không thể tải mã giảm giá.');
      } finally {
        if (!controller.signal.aborted) setVoucherLoading(false);
      }
    };
    loadVouchers();
    return () => controller.abort();
  }, []);

  const selectedItems = useMemo(() => items.filter((item) => selectedKeys.includes(item.key)), [items, selectedKeys]);
  const subtotal = selectedItems.reduce((sum, item) => sum + Number(item.price) * Number(item.quantity), 0);
  const eligibleVouchers = vouchers.filter((voucher) => {
    const now = new Date();
    return voucher.status === 'ACTIVE' && new Date(voucher.start_date) <= now && new Date(voucher.end_date) >= now && voucher.used_count < voucher.usage_limit;
  });
  const eligibleVoucher = eligibleVouchers.find((voucher) => voucher.code === voucherCode && subtotal >= voucher.min_order_amount) || null;
  const discount = calculateVoucherDiscount(eligibleVoucher, subtotal);
  const draftDiscount = calculateVoucherDiscount(draftVoucher, subtotal);
  const draftTotal = Math.max(subtotal - draftDiscount, 0);

  const openVoucherModal = () => {
    setDraftVoucher(eligibleVoucher);
    setVoucherInput('');
    setVoucherError('');
    setShowAllVouchers(false);
    setShowVoucherModal(true);
  };

  const applyVoucher = () => {
    const code = voucherInput.trim().toUpperCase();
    if (!code) { setVoucherError('Vui lòng nhập mã khuyến mãi.'); return; }
    const voucher = eligibleVouchers.find((item) => item.code === code);
    if (!voucher) { setVoucherError('Mã khuyến mãi không tồn tại hoặc không áp dụng cho tài khoản này.'); return; }
    if (subtotal < voucher.min_order_amount) { setVoucherError(`Đơn cần đạt tối thiểu ${formatPrice(voucher.min_order_amount)} để dùng mã này.`); return; }
    setDraftVoucher(voucher);
    setVoucherError('');
  };

  const confirmVoucher = () => {
    setVoucherCode(draftVoucher?.code || '');
    setShowVoucherModal(false);
  };
  const total = Math.max(subtotal - discount, 0);

  const submitOrder = async (event) => {
    event.preventDefault();
    if (submittingRef.current) return;
    setError('');
    const token = localStorage.getItem('accessToken');
    if (!token) { router.replace('/login'); return; }
    if (!user?.id) { setError('Tài khoản chưa có mã người dùng hợp lệ.'); return; }
    if (!selectedItems.length) { setError('Giỏ hàng không có sản phẩm được chọn.'); return; }
    if (!recipientName.trim() || !recipientPhone.trim()) { setError('Vui lòng nhập tên và số điện thoại người nhận.'); return; }
    if (!/^(?:0[35789]\d{8}|\+84[35789]\d{8})$/.test(recipientPhone.trim())) {
      setError('Số điện thoại người nhận không đúng định dạng.'); return;
    }
    if (selectedItems.some((item) => !Number.isInteger(Number(item.id)) || Number(item.id) < 1
        || !Number.isInteger(Number(item.quantity)) || Number(item.quantity) < 1
        || !Number.isFinite(Number(item.price)) || Number(item.price) <= 0 || !item.sku || !item.name)) {
      setError('Thông tin sản phẩm trong giỏ hàng không hợp lệ. Vui lòng chọn lại sản phẩm.'); return;
    }
    const province = getProvinces().find((item) => item.code === address.provinceCode);
    const district = getDistrictsByProvinceCode(address.provinceCode).find((item) => item.code === address.districtCode);
    const ward = getWardsByDistrictCode(address.districtCode).find((item) => item.code === address.wardCode);
    if (!province || !district || !ward || !address.street.trim()) { setError('Vui lòng nhập đầy đủ địa chỉ giao hàng.'); return; }
    const shippingAddress = [address.street.trim(), ward.name, district.name, province.name].join(', ');
    if (shippingAddress.length > 255) { setError('Địa chỉ giao hàng không được vượt quá 255 ký tự.'); return; }

    submittingRef.current = true;
    setIsSubmitting(true);
    try {
      const response = await fetch(`${API_BASE_URL}/api/orders`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
        body: JSON.stringify({
          userId: Number(user.id),
          customerName: recipientName.trim(),
          customerPhone: recipientPhone.trim(),
          customerEmail: recipientEmail.trim() || null,
          shippingAddress,
          paymentMethod: 'COD',
          voucherCode: eligibleVoucher?.code || null,
          note: note.trim() || null,
          items: selectedItems.map((item) => ({
            productId: Number(item.id),
            sku: item.sku,
            productName: item.name,
            productImage: item.image_url || null,
            unitPrice: Number(item.price),
            quantity: Number(item.quantity),
          })),
        }),
      });
      const result = await response.json().catch(() => null);
      if (!response.ok) {
        throw new Error(result?.message || (response.status === 401 || response.status === 403
            ? 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
            : 'Không thể tạo đơn hàng. Vui lòng thử lại.'));
      }
      const orderId = Number(result?.data?.id);
      if (!Number.isInteger(orderId) || orderId < 1) {
        throw new Error('Đơn hàng đã được gửi nhưng chưa nhận được mã đơn. Vui lòng kiểm tra trong tài khoản trước khi đặt lại.');
      }
      try {
        saveCustomerAddress(user, {
          recipient: recipientName.trim(), phone: recipientPhone.trim(),
          province: province.name, district: district.name, ward: ward.name,
          provinceCode: province.code, districtCode: district.code, wardCode: ward.code, street: address.street.trim(),
        });
      } catch (addressError) {
        console.warn('Không thể lưu địa chỉ mặc định trên trình duyệt:', addressError);
      }
      selectedItems.forEach((item) => removeFromCart(item.key));
      sessionStorage.removeItem('techmart-checkout-draft');
      router.push(`/checkout/success?order_id=${orderId}`);
    } catch (cause) {
      setError(cause.message || 'Không thể kết nối Order Service. Vui lòng thử lại.');
    } finally {
      submittingRef.current = false;
      setIsSubmitting(false);
    }
  };

  return (
      <>
        <StoreHeader />
        <main className="checkout-page py-3 py-md-4">
          <div className="container" style={{ maxWidth: 1500 }}>
            <div className="d-flex align-items-center gap-2 bg-white rounded-3 px-3 px-md-4 py-3 mb-3 shadow-sm">
              <div className="small"><Link href="/cart" className="text-dark text-decoration-none fw-semibold">‹ Quay lại giỏ hàng</Link><span className="text-secondary mx-3">/</span><span className="text-secondary">Thông tin thanh toán</span></div>
            </div>

            {!ready ? <div className="bg-white rounded-3 p-5 text-center">Đang tải thông tin thanh toán...</div> : !selectedItems.length ? (
                <section className="bg-white rounded-3 shadow-sm text-center p-5">
                  <h1 className="h5 fw-bold">Không có sản phẩm để thanh toán</h1>
                  <Link href="/cart" className="btn btn-danger rounded-pill px-4 mt-2">Quay lại giỏ hàng</Link>
                </section>
            ) : (
                <form onSubmit={submitOrder}>
                  <div className="row g-3">
                    <section className="col-lg-7 d-flex flex-column gap-3">
                      <div className="checkout-card p-4 p-md-5">
                        <h1 className="h6 fw-bold mb-3">Danh sách sản phẩm</h1>
                        <div className="d-flex flex-column gap-3">
                          {selectedItems.map((item) => (
                              <div key={item.key} className="d-flex align-items-center gap-3 border-bottom pb-3">
                                <img src={item.image_url} alt={item.name} width="88" height="88" className="rounded border p-1" style={{ objectFit: 'contain', flexShrink: 0 }} />
                                <div className="flex-grow-1 min-width-0">
                                  <div className="fw-semibold">{item.name}</div>
                                  <small className="text-secondary">Mã sản phẩm: {item.sku}</small>
                                </div>
                                <div className="text-end text-nowrap"><small className="d-block text-secondary">Số lượng: {item.quantity}</small><strong className="text-danger">{formatPrice(item.price * item.quantity)}</strong></div>
                              </div>
                          ))}
                        </div>
                      </div>

                      <div className="checkout-card p-4 p-md-5">
                        <h2 className="h6 fw-bold mb-3">Thông tin nhận hàng</h2>
                        <div className="row g-3">
                          <div className="col-md-6"><label htmlFor="recipient-name" className="form-label small fw-semibold">Họ và tên</label><input id="recipient-name" className="form-control" required maxLength="100" value={recipientName} onChange={(event) => setRecipientName(event.target.value)} placeholder="Tên người nhận hàng" /></div>
                          <div className="col-md-6"><label htmlFor="recipient-phone" className="form-label small fw-semibold">Số điện thoại</label><input id="recipient-phone" type="tel" className="form-control" required maxLength="20" value={recipientPhone} onChange={(event) => setRecipientPhone(event.target.value)} placeholder="Số điện thoại người nhận" /></div>
                          <div className="col-12"><label htmlFor="recipient-email" className="form-label small fw-semibold">Email nhận thông tin đơn hàng</label><input id="recipient-email" type="email" className="form-control" maxLength="255" value={recipientEmail} onChange={(event) => setRecipientEmail(event.target.value)} placeholder="Email người nhận thông tin đơn hàng" /></div>
                        </div>
                        <div className="border-top mt-3 pt-3">
                          <h3 className="h6 fw-bold mb-3">Địa chỉ</h3>
                          <div className="row g-3">
                            <SearchableAddressSelect id="checkout-province" label="Tỉnh / Thành phố" placeholder="Chọn tỉnh / thành phố" searchPlaceholder="Tìm tỉnh / thành phố..." value={address.provinceCode} options={getProvinces()} onChange={(provinceCode) => setAddress((current) => ({ ...current, provinceCode, districtCode: '', wardCode: '' }))} />
                            <SearchableAddressSelect id="checkout-district" label="Quận / Huyện" placeholder="Chọn quận / huyện" searchPlaceholder="Tìm quận / huyện..." value={address.districtCode} options={getDistrictsByProvinceCode(address.provinceCode)} disabled={!address.provinceCode} onChange={(districtCode) => setAddress((current) => ({ ...current, districtCode, wardCode: '' }))} />
                            <SearchableAddressSelect id="checkout-ward" label="Phường / Xã" placeholder="Chọn phường / xã" searchPlaceholder="Tìm phường / xã..." value={address.wardCode} options={getWardsByDistrictCode(address.districtCode)} disabled={!address.districtCode} onChange={(wardCode) => setAddress((current) => ({ ...current, wardCode }))} />
                            <div className="col-md-6"><label htmlFor="checkout-street" className="form-label small fw-semibold">Địa chỉ cụ thể</label><input id="checkout-street" className="form-control" maxLength="180" value={address.street} onChange={(event) => setAddress((current) => ({ ...current, street: event.target.value }))} placeholder="Số nhà, tên đường..." /></div>
                            <div className="col-12"><label htmlFor="checkout-note" className="form-label small fw-semibold">Ghi chú (nếu có)</label><input id="checkout-note" className="form-control" maxLength="500" value={note} onChange={(event) => setNote(event.target.value)} placeholder="Lưu ý cho người giao hàng" /></div>
                          </div>
                        </div>
                      </div>
                    </section>

                    <aside className="col-lg-5">
                      <div className="checkout-card p-4 p-md-5 mb-3">
                        <h2 className="h6 fw-bold mb-3">Thông tin đơn hàng</h2>
                        <button type="button" className="checkout-voucher mb-3 w-100 text-start border-0" onClick={openVoucherModal} disabled={voucherLoading || Boolean(voucherLoadError)}>
                          <i className="bi bi-ticket-perforated-fill text-danger fs-5" />
                          <span className="flex-grow-1">{eligibleVoucher ? <><strong>{eligibleVoucher.code}</strong><small className="d-block text-secondary">{eligibleVoucher.title}</small></> : <strong>Áp dụng mã giảm giá</strong>}</span>
                          <span className="text-primary fw-semibold small">{eligibleVoucher ? 'Thay đổi' : 'Chọn'} <i className="bi bi-chevron-right" /></span>
                        </button>
                        {voucherLoadError && <p className="small text-danger">{voucherLoadError}</p>}
                        <div className="d-flex justify-content-between mb-2"><span>Số lượng sản phẩm</span><strong>{selectedItems.reduce((sum, item) => sum + Number(item.quantity), 0)}</strong></div>
                        <div className="d-flex justify-content-between mb-2"><span>Tổng tiền hàng</span><strong>{formatPrice(subtotal)}</strong></div>
                        <div className="d-flex justify-content-between mb-2"><span>Phí vận chuyển</span><span className="text-success fw-semibold">Miễn phí</span></div>
                        <div className="d-flex justify-content-between border-top pt-3 mt-3"><span>Giảm giá</span><strong className="text-success">− {formatPrice(discount)}</strong></div>
                        <div className="d-flex justify-content-between align-items-center mt-3"><strong className="fs-6">TỔNG TIỀN</strong><strong className="text-danger fs-5">{formatPrice(total)}</strong></div>
                        {discount > 0 && <small className="d-block text-success text-end mt-1">Bạn đã tiết kiệm {formatPrice(discount)}</small>}
                      </div>

                      <div className="checkout-card p-4 p-md-5">
                        <h2 className="h6 fw-bold mb-3">Chọn phương thức thanh toán</h2>
                        <label className="checkout-payment-option selected">
                          <input type="radio" name="payment" value="COD" checked readOnly />
                          <span className="checkout-payment-icon"><i className="bi bi-cash-coin" /></span>
                          <span className="flex-grow-1"><strong>Thanh toán khi nhận hàng</strong><small className="d-block text-secondary">Thanh toán tiền mặt khi nhận sản phẩm.</small></span>
                        </label>
                        {error && <div className="alert alert-danger py-2 mt-3 mb-0">{error}</div>}
                        <button type="submit" disabled={isSubmitting} className="btn btn-danger w-100 fw-bold py-3 mt-3 rounded-3">{isSubmitting ? 'ĐANG ĐẶT HÀNG...' : 'ĐẶT HÀNG'}</button>
                      </div>

                    </aside>
                  </div>
                </form>
            )}
          </div>
        </main>
        {showVoucherModal && (
            <div className="modal d-block account-profile-drawer-overlay" role="dialog" aria-modal="true" style={{ background: 'rgba(0,0,0,.5)', zIndex: 1080 }} onClick={() => setShowVoucherModal(false)}>
              <div className="modal-dialog account-profile-drawer" onClick={(event) => event.stopPropagation()}>
                <div className="modal-content border-0 overflow-hidden">
                  <div className="modal-header border-bottom"><h2 className="h5 modal-title fw-bold mb-0">Khuyến mãi và ưu đãi</h2><button type="button" className="btn-close" onClick={() => setShowVoucherModal(false)} aria-label="Đóng" /></div>
                  <div className="modal-body p-0" style={{ background: '#f5f5f7' }}>
                    <div className="p-3 border-bottom" style={{ background: 'linear-gradient(180deg, #fff1f2 0%, #ffffff 100%)' }}>
                      <label htmlFor="checkout-voucher-input" className="form-label fw-semibold">Phiếu mua hàng của bạn</label>
                      <div className="input-group">
                        <span className="input-group-text bg-white text-secondary border-end-0"><i className="bi bi-ticket-perforated" /></span>
                        <input id="checkout-voucher-input" className="form-control border-start-0" value={voucherInput} onChange={(event) => setVoucherInput(event.target.value)} placeholder="Nhập mã giảm giá" />
                        <button type="button" className={`btn fw-semibold px-3 ${voucherInput.trim() ? 'btn-danger' : 'btn-light border text-secondary'}`} onClick={applyVoucher}>Áp dụng</button>
                      </div>
                      {voucherError && <div className="small text-danger mt-2">{voucherError}</div>}
                    </div>
                    <div className="p-3">
                      <div className="d-flex justify-content-between align-items-center mt-1 mb-2">
                        <strong>Khuyến mãi cho đơn hàng</strong>
                        {draftVoucher && <button type="button" className="btn btn-link btn-sm text-danger p-0" onClick={() => setDraftVoucher(null)}>Bỏ mã</button>}
                      </div>
                      {eligibleVouchers.length === 0 ? <div className="bg-white rounded-3 p-4 text-center text-secondary small">Hiện chưa có khuyến mãi khả dụng.</div> : (
                          <div className="d-flex flex-column gap-2">
                            {(showAllVouchers ? eligibleVouchers : eligibleVouchers.slice(0, 2)).map((voucher) => {
                              const canUse = subtotal >= voucher.min_order_amount;
                              const selected = draftVoucher?.code === voucher.code;
                              const previewDiscount = calculateVoucherDiscount(voucher, subtotal);
                              return (
                                  <button type="button" key={voucher.id} disabled={!canUse} onClick={() => { setDraftVoucher(selected ? null : voucher); setVoucherError(''); }} className={`checkout-voucher-card text-start ${selected ? 'active' : ''}`}>
                                    <span className="checkout-voucher-icon"><i className="bi bi-cart-check-fill" /></span>
                                    <span className="flex-grow-1"><strong className="d-block">{voucher.title}</strong><small className="d-block text-secondary">Mã: {voucher.code} · Đơn từ {formatPrice(voucher.min_order_amount)}{canUse && previewDiscount > 0 ? ` · Giảm ${formatPrice(previewDiscount)}` : ''}</small><small className="d-block text-secondary mt-1">Hạn dùng: {formatVoucherDate(voucher.end_date)}</small>{!canUse && <small className="d-block text-danger mt-1">Đơn chưa đủ điều kiện áp dụng</small>}</span>
                                    <span className={`checkout-voucher-radio ${selected ? 'checked' : ''}`}>{selected && <i className="bi bi-check-lg" />}</span>
                                  </button>
                              );
                            })}
                            {eligibleVouchers.length > 2 && <button type="button" className="btn btn-link text-decoration-none" onClick={() => setShowAllVouchers((value) => !value)}>{showAllVouchers ? 'Thu gọn' : `Xem thêm ${eligibleVouchers.length - 2} mã khác`}</button>}
                          </div>
                      )}
                    </div>
                  </div>
                  <div className="modal-footer d-flex justify-content-between"><span><small className="d-block text-secondary">Thành tiền sau giảm</small><strong className="text-danger fs-5">{formatPrice(draftTotal)}</strong></span><button type="button" className="btn btn-danger fw-bold px-4" onClick={confirmVoucher}>Xác nhận</button></div>
                </div>
              </div>
            </div>
        )}
        <StoreFooter />
        <style jsx>{`
        .checkout-page { min-height: 100vh; background: #e8e8eb; }
        .checkout-card { background: #fff; border-radius: 14px; box-shadow: 0 2px 8px rgba(22, 34, 51, .06); }
        .checkout-voucher { display: flex; align-items: center; gap: 10px; padding: 12px; background: #f8f8fa; border-radius: 10px; }
        .checkout-voucher-card { display: flex; align-items: center; gap: 12px; padding: 12px; border: 1px solid #e6e8ec; border-radius: 10px; background: #fff; cursor: pointer; }
        .checkout-voucher-card:disabled { cursor: not-allowed; opacity: .6; }
        .checkout-voucher-card.active { border-color: #d70018; box-shadow: 0 0 0 1px #d70018; }
        .checkout-voucher-icon { width: 42px; height: 42px; border-radius: 10px; display: grid; place-items: center; flex-shrink: 0; color: #d70018; background: #fff1f2; font-size: 18px; }
        .checkout-voucher-radio { width: 22px; height: 22px; border: 1px solid #adb5bd; border-radius: 50%; display: grid; place-items: center; flex-shrink: 0; color: #fff; }
        .checkout-voucher-radio.checked { background: #d70018; border-color: #d70018; }
        .checkout-payment-option { display: flex; align-items: center; gap: 12px; padding: 13px 10px; border-top: 1px solid #eceef1; cursor: pointer; }
        .checkout-payment-option input { accent-color: #d70018; width: 18px; height: 18px; flex-shrink: 0; }
        .checkout-payment-option.selected { background: #fff8f8; }
        .checkout-payment-icon { width: 34px; height: 34px; color: #d70018; display: grid; place-items: center; font-size: 19px; flex-shrink: 0; }
        .checkout-payment-option small { margin-top: 3px; line-height: 1.4; }
        .checkout-qr-note { color: #49566b; background: #f2f6ff; border-radius: 8px; padding: 10px 12px; font-size: 13px; }
      `}</style>
      </>
  );
}

export default function CheckoutPage() {
  return <CheckoutPageContent />;
}
