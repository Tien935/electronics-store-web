'use client';

import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect, useMemo, useState } from 'react';
import { readCart, removeFromCart, updateCartQuantity } from '../lib/cart';
import { createDemoOrder, DEMO_ORDERS, DEMO_VOUCHERS, isFirstOrderEligible, loadDemoOrderData, PAYMENT_METHOD_LABELS } from '../lib/demo-orders';
import { getDistrictsByProvinceCode, getProvinces, getWardsByDistrictCode } from 'vn-local-divisions/legacy';
import SearchableAddressSelect from '../../components/SearchableAddressSelect';
import { loadCustomerAddress, saveCustomerAddress } from '../lib/customer-address';
import StoreHeader from '../../components/StoreHeader';
import StoreFooter from '../../components/StoreFooter';

const formatPrice = (price) => new Intl.NumberFormat('vi-VN').format(price) + '₫';
const formatVoucherDate = (value) => {
  if (!value) return '—';
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? value : new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' }).format(date);
};
const calculateVoucherDiscount = (voucher, total) => {
  if (!voucher || total <= 0 || total < voucher.min_order_amount) return 0;
  let discount = voucher.discount_type === 'PERCENTAGE' ? (total * voucher.discount_value) / 100 : voucher.discount_value;
  if (voucher.max_discount_amount != null) discount = Math.min(discount, voucher.max_discount_amount);
  return Math.min(Math.round(discount), total);
};

export default function CartPage() {
  const router = useRouter();
  const [items, setItems] = useState([]);
  const [selectedKeys, setSelectedKeys] = useState([]);
  const [ready, setReady] = useState(false);
  const [user, setUser] = useState(null);
  const [showCheckout, setShowCheckout] = useState(false);
  const [checkoutAddress, setCheckoutAddress] = useState({ provinceCode: '', districtCode: '', wardCode: '', street: '' });
  const [paymentMethod, setPaymentMethod] = useState('COD');
  const [note, setNote] = useState('');
  const [voucherInput, setVoucherInput] = useState('');
  const [appliedVoucher, setAppliedVoucher] = useState(null);
  const [voucherError, setVoucherError] = useState('');
  const [showVoucherModal, setShowVoucherModal] = useState(false);
  const [draftVoucher, setDraftVoucher] = useState(null);
  const [showAllVouchers, setShowAllVouchers] = useState(false);
  const [manualVoucherChoice, setManualVoucherChoice] = useState(false);
  const [orders, setOrders] = useState(DEMO_ORDERS);
  const [vouchers, setVouchers] = useState(DEMO_VOUCHERS);
  const [checkoutError, setCheckoutError] = useState('');

  useEffect(() => {
    const refresh = () => {
      const nextItems = readCart();
      setItems(nextItems);
      setSelectedKeys((current) => current.filter((key) => nextItems.some((item) => item.key === key)));
    };
    const syncOrderData = () => {
      const data = loadDemoOrderData();
      setOrders(data.orders);
      setVouchers(data.vouchers);
    };
    const rawUser = localStorage.getItem('currentUser') || localStorage.getItem('adminUser');
    if (rawUser) { try { setUser(JSON.parse(rawUser)); } catch { localStorage.removeItem('currentUser'); } }
    const initialItems = readCart();
    setItems(initialItems);
    setSelectedKeys(initialItems.map((item) => item.key));
    syncOrderData();
    setReady(true);
    window.addEventListener('cart-updated', refresh);
    window.addEventListener('orders-updated', syncOrderData);
    window.addEventListener('storage', refresh);
    window.addEventListener('storage', syncOrderData);
    return () => {
      window.removeEventListener('cart-updated', refresh);
      window.removeEventListener('orders-updated', syncOrderData);
      window.removeEventListener('storage', refresh);
      window.removeEventListener('storage', syncOrderData);
    };
  }, []);

  const selectedItems = useMemo(() => items.filter((item) => selectedKeys.includes(item.key)), [items, selectedKeys]);
  const selectedTotal = useMemo(() => selectedItems.reduce((sum, item) => sum + item.price * item.quantity, 0), [selectedItems]);
  const selectedCount = selectedItems.reduce((sum, item) => sum + item.quantity, 0);
  const allSelected = items.length > 0 && selectedKeys.length === items.length;
  const toggleItem = (key) => setSelectedKeys((current) => current.includes(key) ? current.filter((itemKey) => itemKey !== key) : [...current, key]);
  const toggleAll = () => setSelectedKeys(allSelected ? [] : items.map((item) => item.key));
  const changeQuantity = (item, quantity) => setItems(updateCartQuantity(item.key, quantity));
  const deleteItem = (item) => {
    setItems(removeFromCart(item.key));
    setSelectedKeys((current) => current.filter((key) => key !== item.key));
  };
  const eligibleVouchers = useMemo(() => {
    const now = new Date();
    const firstOrderOk = isFirstOrderEligible(orders, user);
    return vouchers.filter(
      (item) =>
        item.status === 'ACTIVE' &&
        new Date(item.start_date) <= now &&
        new Date(item.end_date) >= now &&
        item.used_count < item.usage_limit &&
        (!item.first_order_only || firstOrderOk)
    );
  }, [vouchers, orders, user]);

  useEffect(() => {
    if (selectedCount === 0 || selectedTotal <= 0) {
      setAppliedVoucher(null);
      setManualVoucherChoice(false);
      return;
    }
    if (manualVoucherChoice) {
      if (!appliedVoucher) return;
      const stillValid = eligibleVouchers.some((v) => v.code === appliedVoucher.code) && selectedTotal >= appliedVoucher.min_order_amount;
      if (stillValid) return;
    }
    let bestVoucher = null;
    let bestDiscount = 0;
    for (const voucher of eligibleVouchers) {
      const discount = calculateVoucherDiscount(voucher, selectedTotal);
      if (discount > bestDiscount) {
        bestDiscount = discount;
        bestVoucher = voucher;
      }
    }
    setAppliedVoucher(bestVoucher);
  }, [selectedCount, selectedTotal, eligibleVouchers, manualVoucherChoice, appliedVoucher]);

  const calculatedDiscount = useMemo(() => calculateVoucherDiscount(appliedVoucher, selectedTotal), [appliedVoucher, selectedTotal]);
  const finalTotal = Math.max(selectedTotal - calculatedDiscount, 0);
  const draftDiscount = useMemo(() => calculateVoucherDiscount(draftVoucher, selectedTotal), [draftVoucher, selectedTotal]);
  const draftFinalTotal = Math.max(selectedTotal - draftDiscount, 0);

  const openVoucherModal = () => {
    setDraftVoucher(appliedVoucher);
    setVoucherInput('');
    setVoucherError('');
    setShowAllVouchers(false);
    setShowVoucherModal(true);
  };

  const applyVoucher = () => {
    const code = voucherInput.trim().toUpperCase();
    if (!code) { setVoucherError('Vui lòng nhập mã khuyến mãi.'); return; }
    const voucher = eligibleVouchers.find((item) => item.code === code);
    if (!voucher) {
      setVoucherError('Mã khuyến mãi không tồn tại hoặc không áp dụng cho tài khoản này.');
      return;
    }
    if (selectedCount === 0) {
      setVoucherError('Vui lòng chọn ít nhất 1 sản phẩm trước khi áp dụng mã.');
      return;
    }
    if (selectedTotal < voucher.min_order_amount) {
      setVoucherError(`Đơn cần đạt tối thiểu ${formatPrice(voucher.min_order_amount)} để dùng mã này.`);
      return;
    }
    setDraftVoucher(voucher);
    setVoucherError('');
  };

  const confirmVoucherModal = () => {
    setAppliedVoucher(draftVoucher);
    setManualVoucherChoice(true);
    setShowVoucherModal(false);
  };

  const openCheckout = () => {
    if (!selectedItems.length) return;
    if (!user) { router.push('/login'); return; }
    const savedAddress = loadCustomerAddress(user);
    const province = savedAddress && getProvinces().find((item) => item.code === savedAddress.provinceCode || item.name === savedAddress.province || item.shortName === savedAddress.province);
    const district = province && getDistrictsByProvinceCode(province.code).find((item) => item.code === savedAddress.districtCode || item.name === savedAddress.district || item.shortName === savedAddress.district);
    const ward = district && getWardsByDistrictCode(district.code).find((item) => item.code === savedAddress.wardCode || item.name === savedAddress.ward || item.shortName === savedAddress.ward);
    setCheckoutAddress({ provinceCode: savedAddress?.provinceCode || province?.code || '', districtCode: savedAddress?.districtCode || district?.code || '', wardCode: savedAddress?.wardCode || ward?.code || '', street: savedAddress?.street || '' });
    setCheckoutError(''); setShowCheckout(true);
  };

  const submitOrder = (event) => {
    event.preventDefault();
    if (!user?.id) { setCheckoutError('Tài khoản chưa có mã người dùng hợp lệ.'); return; }
    const province = getProvinces().find((item) => item.code === checkoutAddress.provinceCode);
    const district = getDistrictsByProvinceCode(checkoutAddress.provinceCode).find((item) => item.code === checkoutAddress.districtCode);
    const ward = getWardsByDistrictCode(checkoutAddress.districtCode).find((item) => item.code === checkoutAddress.wardCode);
    if (!province || !district || !ward || !checkoutAddress.street.trim()) { setCheckoutError('Vui lòng nhập đầy đủ địa chỉ giao hàng.'); return; }
    const shippingAddress = [checkoutAddress.street.trim(), ward.name, district.name, province.name].join(', ');
    if (shippingAddress.length > 255) { setCheckoutError('Địa chỉ giao hàng không được vượt quá 255 ký tự.'); return; }
    saveCustomerAddress(user, { recipient: user.full_name || user.fullName || user.name || '', phone: user.phone || '', province: province.name, district: district.name, ward: ward.name, provinceCode: province.code, districtCode: district.code, wardCode: ward.code, street: checkoutAddress.street.trim() });
    const order = createDemoOrder({ user, cartItems: selectedItems, shippingAddress, paymentMethod, voucherCode: appliedVoucher?.code || '', note });
    selectedItems.forEach((item) => removeFromCart(item.key));
    setItems(readCart()); setSelectedKeys([]); setAppliedVoucher(null); setVoucherInput(''); setShowCheckout(false);
    router.push(`/account?section=orders&order_id=${order.id}`);
  };

  return (
    <>
    <StoreHeader />
    <main className="py-3 py-md-4" style={{ minHeight: '100vh', background: '#e8e8eb' }}>
      <div className="container" style={{ maxWidth: 1200 }}>
        <div className="d-flex flex-wrap justify-content-between align-items-center gap-2 bg-white rounded-3 px-3 px-md-4 py-3 mb-3 shadow-sm">
          <div className="small"><Link href="/" className="text-dark text-decoration-none fw-semibold">‹ Tiếp tục mua sắm</Link><span className="text-secondary mx-3">/</span><span className="text-secondary">Giỏ hàng của bạn</span></div>
          <div className="rounded-2 bg-primary-subtle text-primary text-center px-3 py-2 small fw-semibold">Thông tin vận chuyển sẽ được xác nhận khi đặt hàng</div>
        </div>

        {!ready ? null : items.length === 0 ? (
          <section className="bg-white rounded-3 shadow-sm text-center p-5">
            <i className="bi bi-cart3 text-secondary" style={{ fontSize: 48 }} />
            <h1 className="h5 fw-bold mt-3">Giỏ hàng đang trống</h1>
            <p className="text-secondary">Hãy chọn sản phẩm bạn muốn mua nhé.</p>
            <Link href="/" className="btn btn-danger px-4">Khám phá sản phẩm</Link>
          </section>
        ) : (
          <div className="row g-3">
            <section className="col-lg-7">
              <div className="bg-white rounded-3 shadow-sm px-3 px-md-4 py-3 mb-3 d-flex flex-wrap justify-content-between align-items-center gap-3">
                <label className="d-flex align-items-center gap-2 mb-0 fw-medium">
                  <input type="checkbox" className="form-check-input mt-0" checked={allSelected} onChange={toggleAll} aria-label="Chọn tất cả sản phẩm" />
                  Tất cả ({items.length})
                </label>
                <button type="button" className="btn btn-outline-primary rounded-pill px-4 fw-semibold" disabled={selectedItems.length === 0}>Mua ngay ({selectedCount})</button>
              </div>

              <div className="d-flex flex-column gap-3">
                {items.map((item) => (
                  <article key={item.key} className="bg-white rounded-3 shadow-sm p-3 p-md-4">
                    <div className="d-flex align-items-center gap-3">
                      <input type="checkbox" className="form-check-input mt-0" checked={selectedKeys.includes(item.key)} onChange={() => toggleItem(item.key)} aria-label={`Chọn ${item.name}`} />
                      <img src={item.image_url} alt={item.name} width="86" height="86" className="rounded border p-1" style={{ objectFit: 'contain', flexShrink: 0 }} />
                      <div className="flex-grow-1 min-width-0">
                        <div className="d-flex justify-content-between align-items-start gap-2">
                          <div><h2 className="h6 fw-bold mb-1">{item.name}</h2><div className="text-secondary small">Phân loại: {item.color || 'Mặc định'}</div></div>
                          <button type="button" className="btn btn-sm text-secondary" onClick={() => deleteItem(item)} aria-label={`Xóa ${item.name}`} title="Xóa sản phẩm"><i className="bi bi-trash3" /></button>
                        </div>
                        <div className="d-flex flex-wrap justify-content-between align-items-center gap-3 mt-3">
                          <span className="small text-secondary">Mã sản phẩm: {item.sku}</span>
                          <div className="d-flex align-items-center gap-3">
                            <strong className="text-danger">{formatPrice(item.price)}</strong>
                            <div className="input-group input-group-sm" style={{ width: 116 }}>
                              <button type="button" className="btn btn-outline-secondary" onClick={() => changeQuantity(item, item.quantity - 1)} aria-label="Giảm số lượng">−</button>
                              <span className="form-control text-center">{item.quantity}</span>
                              <button type="button" className="btn btn-outline-secondary" onClick={() => changeQuantity(item, item.quantity + 1)} aria-label="Tăng số lượng">+</button>
                            </div>
                          </div>
                        </div>
                      </div>
                    </div>
                  </article>
                ))}
              </div>
            </section>

            <aside className="col-lg-5">
              <div className="bg-white rounded-3 shadow-sm p-3 p-md-4">
                <h2 className="h6 fw-bold mb-3">Thông tin đơn hàng</h2>
                <div className="d-flex justify-content-between mb-3"><span>Số lượng sản phẩm</span><strong>{selectedCount}</strong></div>
                <div className="d-flex justify-content-between mb-3"><span>Tổng tiền hàng</span><strong>{formatPrice(selectedTotal)}</strong></div>
                <button
                  type="button"
                  onClick={openVoucherModal}
                  className="w-100 text-start border rounded-3 p-3 mb-3 bg-white d-flex align-items-center justify-content-between gap-2 overflow-hidden"
                  style={{ cursor: 'pointer', minHeight: 68 }}
                >
                  <div className="d-flex align-items-center gap-2 flex-grow-1" style={{ minWidth: 0 }}>
                    <i className="bi bi-ticket-perforated-fill text-danger fs-4 flex-shrink-0" />
                    {selectedCount > 0 && appliedVoucher ? (
                      <div className="flex-grow-1" style={{ minWidth: 0 }}>
                        <div className="d-flex align-items-center gap-2 flex-wrap">
                          <span className="fw-bold text-dark">{appliedVoucher.code}</span>
                          <span className="badge bg-success-subtle text-success">-{formatPrice(calculatedDiscount)}</span>
                        </div>
                        <small className="text-secondary d-block text-wrap">{appliedVoucher.title}</small>
                      </div>
                    ) : (
                      <span className="fw-semibold text-dark text-wrap">Chọn hoặc nhập khuyến mại</span>
                    )}
                  </div>
                  <span className="small text-primary fw-semibold text-nowrap flex-shrink-0">
                    {selectedCount > 0 && appliedVoucher ? 'Thay đổi' : ''} <i className="bi bi-chevron-right" />
                  </span>
                </button>
                <div className="d-flex justify-content-between mb-3"><span>Phí vận chuyển</span><span className="text-secondary">Tính khi đặt hàng</span></div>
                <hr />
                <div className="d-flex justify-content-between mb-2 text-success"><span>Giảm giá</span><strong>− {formatPrice(calculatedDiscount)}</strong></div>
                <div className="d-flex justify-content-between align-items-center mb-3"><strong>THÀNH TIỀN</strong><strong className="text-danger fs-5">{formatPrice(finalTotal)}</strong></div>
                <button type="button" className="btn btn-danger w-100 fw-bold py-3 rounded-3" disabled={selectedCount === 0} onClick={openCheckout}>MUA NGAY ({selectedCount})</button>
              </div>
            </aside>
          </div>
        )}
      </div>
      {showVoucherModal && (() => {
        const displayedVouchers = showAllVouchers ? eligibleVouchers : eligibleVouchers.slice(0, 2);
        const hiddenCount = Math.max(eligibleVouchers.length - 2, 0);
        return (
          <div className="modal d-block account-profile-drawer-overlay" role="dialog" aria-modal="true" style={{ background: 'rgba(0,0,0,.5)', zIndex: 1080 }} onClick={() => setShowVoucherModal(false)}>
            <div className="modal-dialog account-profile-drawer" onClick={(event) => event.stopPropagation()}>
              <div className="modal-content border-0 overflow-hidden">
                <div className="modal-header border-bottom">
                  <h2 className="h5 modal-title fw-bold mb-0">Khuyến mãi và ưu đãi</h2>
                  <button type="button" className="btn-close" onClick={() => setShowVoucherModal(false)} aria-label="Đóng" />
                </div>

                <div className="modal-body p-0" style={{ background: '#f5f5f7' }}>
                  <div className="p-3 border-bottom" style={{ background: 'linear-gradient(180deg, #fff1f2 0%, #ffffff 100%)' }}>
                    <div className="fw-semibold mb-2">Phiếu mua hàng của bạn</div>
                    <div className="input-group">
                      <span className="input-group-text bg-white text-secondary border-end-0">
                        <i className="bi bi-ticket-perforated" />
                      </span>
                      <input
                        type="text"
                        className="form-control border-start-0"
                        placeholder="Nhập phiếu mua hàng"
                        value={voucherInput}
                        onChange={(event) => setVoucherInput(event.target.value)}
                      />
                      <button
                        type="button"
                        className={`btn fw-semibold px-3 ${voucherInput.trim() ? 'btn-danger' : 'btn-light border text-secondary'}`}
                        onClick={applyVoucher}
                      >
                        Áp dụng
                      </button>
                    </div>
                    {voucherError && <small className="text-danger d-block mt-2">{voucherError}</small>}
                  </div>

                  <div className="p-3">
                    <div className="fw-semibold text-dark mb-2">Khuyến mãi cho đơn hàng</div>
                    {eligibleVouchers.length === 0 ? (
                      <div className="bg-white rounded-3 p-4 text-center text-secondary small">Hiện chưa có khuyến mãi khả dụng.</div>
                    ) : (
                      <div className="d-flex flex-column gap-2">
                        {displayedVouchers.map((voucher) => {
                          const canUse = selectedCount > 0 && selectedTotal >= voucher.min_order_amount;
                          const isSelected = draftVoucher?.code === voucher.code;
                          const previewDiscount = calculateVoucherDiscount(voucher, selectedTotal);
                          return (
                            <div
                              key={voucher.id}
                              onClick={() => {
                                if (!canUse) return;
                                setDraftVoucher((prev) => (prev?.code === voucher.code ? null : voucher));
                                setVoucherError('');
                              }}
                              className={`bg-white rounded-3 p-3 border d-flex align-items-center gap-3 ${isSelected ? 'border-danger' : 'border-light-subtle'}`}
                              style={{ cursor: canUse ? 'pointer' : 'not-allowed', opacity: canUse ? 1 : 0.65 }}
                            >
                              <div
                                className="rounded-3 d-flex align-items-center justify-content-center flex-shrink-0"
                                style={{ width: 52, height: 52, background: '#fff1f2', color: '#d70018' }}
                              >
                                <i className={`bi ${voucher.first_order_only ? 'bi-stars' : 'bi-cart-check-fill'} fs-4`} />
                              </div>

                              <div className="flex-grow-1" style={{ minWidth: 0 }}>
                                <div className="fw-bold text-dark" style={{ fontSize: '0.95rem' }}>{voucher.title}</div>
                                <div className="small text-secondary">
                                  Mã: <strong>{voucher.code}</strong>
                                  {voucher.min_order_amount > 0 ? ` · Đơn từ ${formatPrice(voucher.min_order_amount)}` : ' · Áp dụng mọi đơn'}
                                  {canUse && previewDiscount > 0 ? ` · Giảm ${formatPrice(previewDiscount)}` : ''}
                                </div>
                                {!canUse && (
                                  <div className="small text-danger mt-1">
                                    {selectedCount === 0
                                      ? 'Chọn sản phẩm trong giỏ để áp dụng'
                                      : `Cần mua thêm ${formatPrice(voucher.min_order_amount - selectedTotal)} để dùng mã này`}
                                  </div>
                                )}
                                <div className="small text-muted mt-1">
                                  <i className="bi bi-clock me-1" />HSD: {formatVoucherDate(voucher.end_date)}
                                </div>
                              </div>

                              <button
                                type="button"
                                disabled={!canUse}
                                aria-label={`Chọn mã ${voucher.code}`}
                                className="btn p-0 rounded-circle d-flex align-items-center justify-content-center flex-shrink-0"
                                style={{
                                  width: 24,
                                  height: 24,
                                  background: isSelected ? '#d70018' : '#fff',
                                  border: isSelected ? '1px solid #d70018' : '1.5px solid #adb5bd',
                                  color: '#fff',
                                }}
                              >
                                {isSelected && <i className="bi bi-check-lg" style={{ fontSize: '0.8rem' }} />}
                              </button>
                            </div>
                          );
                        })}
                      </div>
                    )}

                    {hiddenCount > 0 && (
                      <div className="text-center mt-3">
                        <button
                          type="button"
                          className="btn btn-link text-primary text-decoration-none fw-semibold small"
                          onClick={() => setShowAllVouchers((prev) => !prev)}
                        >
                          {showAllVouchers ? (
                            <>Thu gọn <i className="bi bi-chevron-up ms-1" /></>
                          ) : (
                            <>Xem thêm {hiddenCount} khuyến mãi khác <i className="bi bi-chevron-down ms-1" /></>
                          )}
                        </button>
                      </div>
                    )}
                  </div>
                </div>

                <div className="modal-footer d-block bg-white border-top">
                  <div className="small text-secondary mb-2">
                    {draftVoucher ? `Đã chọn 1 khuyến mãi và ưu đãi (${draftVoucher.code})` : 'Chưa chọn khuyến mãi và ưu đãi'}
                  </div>
                  <div className="d-flex justify-content-between align-items-center gap-3">
                    <div>
                      <div className="fw-bold text-danger fs-5 lh-1">{formatPrice(draftFinalTotal)}</div>
                      {draftDiscount > 0 && <small className="text-danger">Tiết kiệm {formatPrice(draftDiscount)}</small>}
                    </div>
                    <button type="button" className="btn btn-danger fw-bold px-4 py-2 rounded-3" onClick={confirmVoucherModal}>
                      Xác nhận
                    </button>
                  </div>
                </div>
              </div>
            </div>
          </div>
        );
      })()}

      {showCheckout && <div className="modal d-block" role="dialog" aria-modal="true" style={{ background: 'rgba(0,0,0,.5)', zIndex: 1080 }} onClick={() => setShowCheckout(false)}><div className="modal-dialog modal-dialog-centered modal-lg modal-dialog-scrollable" onClick={(event) => event.stopPropagation()}><form className="modal-content border-0 rounded-4" onSubmit={submitOrder}>
        <div className="modal-header"><div><h2 className="h5 modal-title fw-bold">Thông tin đặt hàng</h2><small className="text-muted">Địa chỉ này sẽ được lưu vào thông tin cá nhân của bạn.</small></div><button type="button" className="btn-close" onClick={() => setShowCheckout(false)} aria-label="Đóng" /></div>
        <div className="modal-body"><div className="mb-3"><label className="form-label fw-semibold">Người đặt</label><div className="form-control bg-light">{user?.full_name || user?.fullName || user?.name} · {user?.phone || user?.email}</div></div>
          <div className="row g-3 mb-3">
            <SearchableAddressSelect id="checkout-province" label="Tỉnh / Thành phố" placeholder="Chọn tỉnh / thành phố" searchPlaceholder="Tìm tỉnh / thành phố..." value={checkoutAddress.provinceCode} options={getProvinces()} onChange={(provinceCode) => setCheckoutAddress((current) => ({ ...current, provinceCode, districtCode: '', wardCode: '' }))} />
            <SearchableAddressSelect id="checkout-district" label="Quận / Huyện" placeholder="Chọn quận / huyện" searchPlaceholder="Tìm quận / huyện..." value={checkoutAddress.districtCode} options={getDistrictsByProvinceCode(checkoutAddress.provinceCode)} disabled={!checkoutAddress.provinceCode} onChange={(districtCode) => setCheckoutAddress((current) => ({ ...current, districtCode, wardCode: '' }))} />
            <SearchableAddressSelect id="checkout-ward" label="Phường / Xã" placeholder="Chọn phường / xã" searchPlaceholder="Tìm phường / xã..." value={checkoutAddress.wardCode} options={getWardsByDistrictCode(checkoutAddress.districtCode)} disabled={!checkoutAddress.districtCode} onChange={(wardCode) => setCheckoutAddress((current) => ({ ...current, wardCode }))} />
            <div className="col-md-6"><label htmlFor="shipping-address" className="form-label fw-semibold">Địa chỉ cụ thể <span className="text-danger">*</span></label><input id="shipping-address" className="form-control" maxLength="180" required value={checkoutAddress.street} onChange={(event) => setCheckoutAddress((current) => ({ ...current, street: event.target.value }))} placeholder="Số nhà, tên đường..." /></div>
          </div>
          <div className="mb-3"><label htmlFor="payment-method" className="form-label fw-semibold">Phương thức thanh toán</label><select id="payment-method" className="form-select" value={paymentMethod} onChange={(event) => setPaymentMethod(event.target.value)}>{Object.entries(PAYMENT_METHOD_LABELS).map(([key, label]) => <option value={key} key={key}>{label}</option>)}</select></div>
          <div className="mb-3"><label htmlFor="order-note" className="form-label fw-semibold">Ghi chú</label><textarea id="order-note" className="form-control" rows="2" maxLength="500" value={note} onChange={(event) => setNote(event.target.value)} placeholder="Ghi chú cho đơn hàng (không bắt buộc)" /></div>
          {checkoutError && <div className="alert alert-danger py-2">{checkoutError}</div>}
          <div className="d-flex justify-content-between"><span>Tổng tiền hàng</span><strong>{formatPrice(selectedTotal)}</strong></div><div className="d-flex justify-content-between text-success"><span>Giảm giá</span><strong>− {formatPrice(calculatedDiscount)}</strong></div><div className="d-flex justify-content-between border-top mt-2 pt-2 fw-bold"><span>Thành tiền</span><strong className="text-danger">{formatPrice(finalTotal)}</strong></div>
        </div><div className="modal-footer"><button type="button" className="btn btn-outline-secondary rounded-pill" onClick={() => setShowCheckout(false)}>Quay lại</button><button type="submit" className="btn btn-danger rounded-pill px-4">Tạo đơn hàng</button></div>
      </form></div></div>}
    </main>
    <StoreFooter />
    </>
  );
}

