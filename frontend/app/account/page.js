'use client';

import Link from 'next/link';
import { useEffect, useMemo, useState } from 'react';
import { useRouter } from 'next/navigation';
import StoreHeader from '../../components/StoreHeader';
import StoreFooter from '../../components/StoreFooter';
import { getDistrictsByProvinceCode, getProvinces, getWardsByDistrictCode } from 'vn-local-divisions/legacy';
import SearchableAddressSelect from '../../components/SearchableAddressSelect';
import { formatCustomerAddress, loadCustomerAddress, saveCustomerAddress } from '../lib/customer-address';
import {
  DEMO_ORDERS,
  DEMO_ORDER_ITEMS,
  DEMO_ORDER_STATUS_HISTORY,
  ORDER_STATUS_BADGES,
  ORDER_STATUS_LABELS,
  PAYMENT_METHOD_LABELS,
  PAYMENT_STATUS_LABELS,
  DEMO_VOUCHERS,
  formatOrderDate,
  loadDemoOrderData,
} from '../lib/demo-orders';

const API_BASE_URL =
    process.env.NEXT_PUBLIC_API_BASE_URL || 'http://localhost:8080';

const mapOrder = (order) => ({
  ...order,
  order_code: order.orderCode,
  user_id: order.userId,
  created_at: order.createdAt,
  updated_at: order.updatedAt,
  customer_name: order.customerName,
  customer_phone: order.customerPhone,
  customer_email: order.customerEmail,
  shipping_address: order.shippingAddress,
  payment_method: order.paymentMethod,
  payment_status: order.paymentStatus,
  voucher_code: order.voucherCode,
  total_amount: order.totalAmount,
  discount_amount: order.discountAmount,
  final_amount: order.finalAmount,
  items: (order.items || []).map((item) => ({
    ...item,
    order_id: order.id,
    product_name: item.productName,
    product_image: item.productImage,
    variant_name: item.variantName,
    total_price: item.totalPrice,
  })),
});

const formatDate = (value) => {
  if (!value) return 'Chưa có thông tin';
  const date = new Date(value);
  return Number.isNaN(date.getTime())
    ? value
    : new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', year: 'numeric' }).format(date);
};

const formatMoney = (value = 0) => `${Number(value).toLocaleString('vi-VN')}₫`;

const LEGACY_PROVINCES = getProvinces();

const sections = [
  { id: 'overview', label: 'Tổng quan', icon: 'bi-house-door' },
  { id: 'orders', label: 'Đơn hàng của tôi', icon: 'bi-box-seam' },
  { id: 'profile', label: 'Thông tin tài khoản', icon: 'bi-person-vcard' },
];

function OrderCard({ order, itemCount, onDetails, compact = false }) {
  return (
    <article className="border rounded-4 bg-white overflow-hidden">
      <div className="d-flex justify-content-between align-items-center flex-wrap gap-2 px-3 px-md-4 py-3 border-bottom">
        <div className="d-flex align-items-center flex-wrap gap-2">
          <strong>{order.order_code}</strong>
          <span className="text-muted">·</span>
          <span className="text-muted">{formatOrderDate(order.created_at)}</span>
          <span className="text-muted">·</span>
          <span className="text-muted">{itemCount} sản phẩm</span>
        </div>
        <span className={`badge rounded-pill ${ORDER_STATUS_BADGES[order.status] || 'bg-secondary'}`}>
          {ORDER_STATUS_LABELS[order.status] || order.status}
        </span>
      </div>
      <div className="d-flex justify-content-between align-items-center flex-wrap gap-3 px-3 px-md-4 py-3">
        <div>
          <div className="text-muted small">Tổng thanh toán</div>
          <strong className="text-danger fs-5">{formatMoney(order.final_amount)}</strong>
        </div>
        <div className="d-flex gap-2">
          <button className="btn btn-outline-primary rounded-pill" onClick={() => onDetails(order)}>Xem chi tiết</button>
          {!compact && <Link href="/products" className="btn btn-danger rounded-pill">Mua sắm</Link>}
        </div>
      </div>
    </article>
  );
}

export default function AccountPage() {
  const router = useRouter();
  const [user, setUser] = useState(null);
  const [accountError, setAccountError] = useState('');
  const [activeSection, setActiveSection] = useState('overview');
  const [selectedOrder, setSelectedOrder] = useState(null);
  const [orders, setOrders] = useState([]);
  const [orderItems, setOrderItems] = useState([]);
  const [orderHistory, setOrderHistory] = useState([]);
  const [vouchers, setVouchers] = useState([]);
  const [ordersLoading, setOrdersLoading] = useState(true);
  const [ordersError, setOrdersError] = useState('');
  const [savedAddress, setSavedAddress] = useState(null);
  const [showProfileModal, setShowProfileModal] = useState(false);
  const [profileForm, setProfileForm] = useState({ full_name: '', phone: '', email: '', provinceCode: '', districtCode: '', wardCode: '', street: '' });
  const [profileError, setProfileError] = useState('');
  const [showEmailNotice, setShowEmailNotice] = useState(false);
  const [isSavingProfile, setIsSavingProfile] = useState(false);

  useEffect(() => {
    const controller = new AbortController();

    const loadAccount = async () => {
      const rawUser = localStorage.getItem('currentUser');
      const token = localStorage.getItem('accessToken');

      if (!rawUser || !token) {
        router.replace('/login');
        return;
      }

      try {
        const savedUser = JSON.parse(rawUser);
        const roles = Array.isArray(savedUser.roles) ? savedUser.roles : [];

        if (savedUser.role === 'ADMIN' || roles.includes('ADMIN')) {
          router.replace('/admin');
          return;
        }

        if (savedUser.role === 'STAFF' || roles.includes('STAFF')) {
          router.replace('/staff/orders');
          return;
        }

        const response = await fetch(`${API_BASE_URL}/api/account/me`, {
          headers: { Authorization: `Bearer ${token}` },
          signal: controller.signal,
        });

        if (response.status === 401 || response.status === 403) {
          localStorage.removeItem('currentUser');
          localStorage.removeItem('accessToken');
          router.replace('/login');
          return;
        }

        if (!response.ok) {
          throw new Error('Không thể tải thông tin tài khoản.');
        }

        const profile = await response.json();

        const updatedUser = {
          ...savedUser,
          id: profile.id,
          full_name: profile.fullName,
          fullName: profile.fullName,
          name: profile.fullName,
          phone: profile.phone || '',
          email: profile.email,
          created_at: profile.createdAt,
          createdAt: profile.createdAt,
        };

        localStorage.setItem('currentUser', JSON.stringify(updatedUser));
        setUser(updatedUser);
        window.dispatchEvent(new Event('auth-changed'));
      } catch (error) {
        if (error.name !== 'AbortError') {
          console.error('Lỗi tải hồ sơ:', error);
          setAccountError('Không thể tải thông tin tài khoản. Vui lòng thử lại.');
        }
      }
    };

    loadAccount();
    return () => controller.abort();
  }, [router]);

  useEffect(() => {
    const rawUser = localStorage.getItem('currentUser');
    if (!rawUser) { router.replace('/login'); return; }
    try {
      const savedUser = JSON.parse(rawUser);
      const roles = Array.isArray(savedUser.roles) ? savedUser.roles : [];
      if (savedUser.role === 'ADMIN' || roles.includes('ADMIN')) { router.replace('/admin'); return; }
      if (savedUser.role === 'STAFF' || roles.includes('STAFF')) { router.replace('/staff/orders'); return; }
      setUser(savedUser);
    } catch {
      localStorage.removeItem('currentUser');
      router.replace('/login');
    }
  }, [router]);

  useEffect(() => {
    if (!user?.id) return;

    const controller = new AbortController();

    const loadAddress = async () => {
      const token = localStorage.getItem('accessToken');

      try {
        const response = await fetch(
            `${API_BASE_URL}/api/account/addresses/default`,
            {
              headers: { Authorization: `Bearer ${token}` },
              signal: controller.signal,
            }
        );

        if (response.status === 204) {
          // Giữ địa chỉ cũ trên trình duyệt để chưa làm mất dữ liệu
          // của khách hàng trước khi hoàn tất bước chuyển đổi.
          setSavedAddress(loadCustomerAddress(user));
          return;
        }

        if (!response.ok) {
          throw new Error('Không thể tải địa chỉ.');
        }

        const address = await response.json();
        setSavedAddress(address);

        // Checkout hiện vẫn đọc customer-address.js, nên tạm đồng bộ
        // bản địa chỉ từ MySQL sang đó.
        saveCustomerAddress(user, address);
      } catch (error) {
        if (error.name !== 'AbortError') {
          console.error('Lỗi tải địa chỉ:', error);
        }
      }
    };

    loadAddress();
    return () => controller.abort();
  }, [user?.id]);

  useEffect(() => {
    if (!user?.id) return;

    const controller = new AbortController();

    const loadOrders = async () => {
      setOrdersLoading(true);
      setOrdersError('');

      try {
        const token = localStorage.getItem('accessToken');
        if (!token || token.startsWith('demo-')) {
          throw new Error('Vui lòng đăng nhập bằng tài khoản thật để xem đơn hàng.');
        }

        const response = await fetch(`${API_BASE_URL}/api/orders/me`, {
          headers: { Authorization: `Bearer ${token}` },
          signal: controller.signal,
        });

        if (!response.ok) {
          throw new Error('Không thể tải đơn hàng. Vui lòng thử lại.');
        }

        const result = await response.json();
        const loadedOrders = (result.data || []).map(mapOrder);

        setOrders(loadedOrders);
        setOrderItems(loadedOrders.flatMap((order) => order.items));
      } catch (error) {
        if (!controller.signal.aborted) {
          setOrdersError(error.message || 'Không thể tải đơn hàng.');
        }
      } finally {
        if (!controller.signal.aborted) {
          setOrdersLoading(false);
        }
      }
    };

    loadOrders();
    return () => controller.abort();
  }, [user?.id]);

  const customerOrders = useMemo(
    () => user ? orders.filter((order) => Number(order.user_id) === Number(user.id)) : [],
    [orders, user],
  );

  if (!user) {
    return (
        <div className="min-vh-100 d-flex align-items-center justify-content-center text-muted">
          {accountError || 'Đang tải tài khoản...'}
        </div>
    );
  }

  const displayName = user.full_name || user.fullName || user.name || user.email || 'Khách hàng';
  const completedOrders = customerOrders.filter((order) => order.status === 'DELIVERED').length;
  const pendingOrders = customerOrders.filter((order) => !['DELIVERED', 'CANCELLED', 'REFUNDED'].includes(order.status)).length;
  const recentOrders = customerOrders.slice(0, 3);
  const orderItemCount = (order) => orderItems.filter((item) => item.order_id === order.id).length;
  const defaultAddressText = formatCustomerAddress(savedAddress);
  const openProfileModal = () => {
    const province = savedAddress && LEGACY_PROVINCES.find((item) => item.code === savedAddress.provinceCode || item.name === savedAddress.province || item.shortName === savedAddress.province);
    const district = province && getDistrictsByProvinceCode(province.code).find((item) => item.code === savedAddress.districtCode || item.name === savedAddress.district || item.shortName === savedAddress.district);
    const ward = district && getWardsByDistrictCode(district.code).find((item) => item.code === savedAddress.wardCode || item.name === savedAddress.ward || item.shortName === savedAddress.ward);
    setProfileError('');
    setShowEmailNotice(false);
    setProfileForm({
      full_name: user.full_name || user.fullName || user.name || '',
      phone: user.phone || '',
      email: user.email || '',
      provinceCode: savedAddress?.provinceCode || province?.code || '',
      districtCode: savedAddress?.districtCode || district?.code || '',
      wardCode: savedAddress?.wardCode || ward?.code || '',
      street: savedAddress?.street || '',
    });
    setShowProfileModal(true);
  };
  const saveProfile = async (event) => {
    event.preventDefault();
    setProfileError('');

    const fullName = profileForm.full_name.trim();
    const phone = (profileForm.phone || '').trim();
    const street = (profileForm.street || '').trim();

    const hasAddressData = Boolean(
        profileForm.provinceCode ||
        profileForm.districtCode ||
        profileForm.wardCode ||
        street
    );

    if (!fullName) {
      setProfileError('Vui lòng nhập họ tên.');
      return;
    }

    if (fullName.length > 150) {
      setProfileError('Họ tên không được vượt quá 150 ký tự.');
      return;
    }

    if (phone && !/^(?:0[35789]\d{8}|\+84[35789]\d{8})$/.test(phone)) {
      setProfileError('Số điện thoại không đúng định dạng.');
      return;
    }

    if (hasAddressData && !phone) {
      setProfileError('Vui lòng nhập số điện thoại khi lưu địa chỉ.');
      return;
    }

    const province = LEGACY_PROVINCES.find(
        (item) => item.code === profileForm.provinceCode
    );
    const district = getDistrictsByProvinceCode(
        profileForm.provinceCode
    ).find((item) => item.code === profileForm.districtCode);
    const ward = getWardsByDistrictCode(
        profileForm.districtCode
    ).find((item) => item.code === profileForm.wardCode);

    if (hasAddressData && (!province || !district || !ward || !street)) {
      setProfileError(
          'Vui lòng chọn đủ tỉnh/thành, quận/huyện, phường/xã và nhập địa chỉ cụ thể.'
      );
      return;
    }

    const token = localStorage.getItem('accessToken');
    if (!token || token.startsWith('demo-')) {
      setProfileError('Vui lòng đăng nhập bằng tài khoản thật.');
      return;
    }

    setIsSavingProfile(true);

    try {
      const response = await fetch(`${API_BASE_URL}/api/account/me`, {
        method: 'PATCH',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${token}`,
        },
        body: JSON.stringify({
          fullName,
          phone: phone || null,
        }),
      });

      const result = await response.json();

      if (!response.ok) {
        throw new Error(result.message || 'Không thể cập nhật hồ sơ.');
      }

      const nextUser = {
        ...user,
        full_name: result.fullName,
        fullName: result.fullName,
        name: result.fullName,
        phone: result.phone || '',
        email: result.email,
      };

// Hồ sơ đã được API lưu thành công: đồng bộ ngay lên giao diện.
      localStorage.setItem('currentUser', JSON.stringify(nextUser));
      setUser(nextUser);
      window.dispatchEvent(new Event('auth-changed'));

      if (hasAddressData) {
        const addressResponse = await fetch(
            `${API_BASE_URL}/api/account/addresses/default`,
            {
              method: 'PUT',
              headers: {
                'Content-Type': 'application/json',
                Authorization: `Bearer ${token}`,
              },
              body: JSON.stringify({
                recipient: nextUser.full_name,
                phone,
                provinceCode: province.code,
                province: province.name,
                districtCode: district.code,
                district: district.name,
                wardCode: ward.code,
                ward: ward.name,
                street,
              }),
            }
        );

        if (!addressResponse.ok) {
          throw new Error(
              'Hồ sơ đã lưu, nhưng không thể lưu địa chỉ. Vui lòng thử lại.'
          );
        }

        const saved = await addressResponse.json();
        setSavedAddress(saved);
        saveCustomerAddress(nextUser, saved);
      } else if (savedAddress) {
        const addressResponse = await fetch(
            `${API_BASE_URL}/api/account/addresses/default`,
            {
              method: 'DELETE',
              headers: { Authorization: `Bearer ${token}` },
            }
        );

        if (!addressResponse.ok) {
          throw new Error(
              'Hồ sơ đã lưu, nhưng không thể xóa địa chỉ. Vui lòng thử lại.'
          );
        }

        setSavedAddress(null);
        saveCustomerAddress(nextUser, null);
      }

      setShowProfileModal(false);
    } catch (error) {
      setProfileError(error.message || 'Không thể kết nối máy chủ.');
    } finally {
      setIsSavingProfile(false);
    }
  };

  return (
    <main className="min-vh-100" style={{ background: '#f4f6f8' }}>
      <StoreHeader />

      <div className="container py-4 py-lg-5">
        <div className="small text-muted mb-3"><Link href="/" className="text-muted text-decoration-none">Trang chủ</Link> / Tài khoản</div>
        <div className="row g-4 align-items-start">
          <aside className="col-lg-3">
            <div className="card border-0 shadow-sm rounded-4 overflow-hidden">
              <div className="p-4 d-flex align-items-center gap-3 border-bottom">
                <div className="rounded-circle bg-danger-subtle text-danger d-flex align-items-center justify-content-center fw-bold fs-4 flex-shrink-0" style={{ width: 58, height: 58 }}>
                  {displayName.trim().slice(0, 1).toLocaleUpperCase('vi')}
                </div>
                <div className="min-w-0">
                  <div className="fw-bold text-truncate">{displayName}</div>
                  <div className="small text-muted text-truncate">{user.phone || user.email}</div>
                </div>
              </div>
              <nav className="p-2" aria-label="Mục tài khoản">
                {sections.map((section) => (
                  <button
                    key={section.id}
                    className={`btn w-100 text-start rounded-3 px-3 py-3 mb-1 ${activeSection === section.id ? 'btn-danger' : 'btn-light'}`}
                    onClick={() => setActiveSection(section.id)}
                    aria-current={activeSection === section.id ? 'page' : undefined}
                  >
                    <i className={`bi ${section.icon} me-2`} />{section.label}
                  </button>
                ))}
              </nav>
            </div>
          </aside>

          <section className="col-lg-9">
            {activeSection === 'overview' && (
              <>
                <div className="card border-0 shadow-sm rounded-4 mb-4">
                  <div className="card-body p-4 p-lg-5 d-flex justify-content-between align-items-center flex-wrap gap-3">
                    <div>
                      <div className="text-danger fw-semibold mb-2">TÀI KHOẢN KHÁCH HÀNG</div>
                      <h1 className="h3 fw-bold mb-2">Xin chào, {displayName}</h1>
                      <p className="text-muted mb-0">Theo dõi đơn hàng và thông tin tài khoản của bạn tại đây.</p>
                    </div>
                  </div>
                </div>

                <div className="row g-3 mb-4">
                  <div className="col-md-4"><div className="card border-0 shadow-sm rounded-4 h-100"><div className="card-body p-4"><div className="text-muted">Tổng đơn hàng</div><div className="fs-2 fw-bold mt-2">{customerOrders.length}</div></div></div></div>
                  <div className="col-md-4"><div className="card border-0 shadow-sm rounded-4 h-100"><div className="card-body p-4"><div className="text-muted">Đang xử lý</div><div className="fs-2 fw-bold text-warning mt-2">{pendingOrders}</div></div></div></div>
                  <div className="col-md-4"><div className="card border-0 shadow-sm rounded-4 h-100"><div className="card-body p-4"><div className="text-muted">Đã hoàn tất</div><div className="fs-2 fw-bold text-success mt-2">{completedOrders}</div></div></div></div>
                </div>

                <div className="d-flex justify-content-between align-items-center gap-3 mb-3">
                  <h2 className="h4 fw-bold mb-0">Đơn hàng gần đây</h2>
                  <button className="btn btn-link text-decoration-none" onClick={() => setActiveSection('orders')}>Xem tất cả <i className="bi bi-chevron-right" /></button>
                </div>
                {recentOrders.length ? (
                  <div className="d-grid gap-3">
                    {recentOrders.map((order) => <OrderCard key={order.id} order={order} itemCount={orderItemCount(order)} onDetails={setSelectedOrder} compact />)}
                  </div>
                ) : (
                  <div className="card border-0 shadow-sm rounded-4 text-center p-5">
                    <i className="bi bi-box-seam text-muted" style={{ fontSize: 42 }} />
                    <p className="text-muted mt-3 mb-3">Bạn chưa có đơn hàng nào.</p>
                    <Link href="/products" className="btn btn-danger rounded-pill px-4 align-self-center">Khám phá sản phẩm</Link>
                  </div>
                )}
              </>
            )}

            {activeSection === 'orders' && (
                <div className="card border-0 shadow-sm rounded-4">
                  <div className="card-body p-4 p-lg-5">
                    <div className="d-flex justify-content-between align-items-start flex-wrap gap-2 mb-4">
                      <div>
                        <h1 className="h3 fw-bold mb-1">Đơn hàng của tôi</h1>
                        <p className="text-muted mb-0">
                          Xem trạng thái và thông tin các đơn hàng của bạn.
                        </p>
                      </div>
                      <span className="badge rounded-pill bg-danger-subtle text-danger px-3 py-2">
          {customerOrders.length} đơn hàng
        </span>
                    </div>

                    {ordersLoading ? (
                        <p className="text-muted">Đang tải đơn hàng...</p>
                    ) : ordersError ? (
                        <div className="alert alert-danger" role="alert">
                          {ordersError}
                        </div>
                    ) : customerOrders.length ? (
                        <div className="d-grid gap-3">
                          {customerOrders.map((order) => (
                              <OrderCard
                                  key={order.id}
                                  order={order}
                                  itemCount={orderItemCount(order)}
                                  onDetails={setSelectedOrder}
                              />
                          ))}
                        </div>
                    ) : (
                        <div className="text-center border rounded-4 p-5">
                          <i className="bi bi-receipt text-muted" style={{ fontSize: 44 }} />
                          <p className="text-muted mt-3">
                            Chưa có đơn hàng nào gắn với tài khoản này.
                          </p>
                          <Link href="/products" className="btn btn-danger rounded-pill px-4">
                            Khám phá sản phẩm
                          </Link>
                        </div>
                    )}
                  </div>
                </div>
            )}

            {activeSection === 'profile' && (
              <div className="card border-0 shadow-sm rounded-4">
                <div className="card-body p-4 p-lg-5">
                  <div className="d-flex justify-content-between align-items-center flex-wrap gap-3 mb-4">
                    <h1 className="h5 fw-bold mb-0">Thông tin cá nhân</h1>
                    <button type="button" className="btn btn-link text-danger text-decoration-none p-0" onClick={openProfileModal}><i className="bi bi-pencil-square me-2" />Cập nhật</button>
                  </div>
                  <div className="row g-3">
                    <div className="col-md-6"><div className="border-bottom py-3 d-flex justify-content-between gap-3"><span className="text-muted">Họ và tên:</span><strong className="text-end">{displayName}</strong></div></div>
                    <div className="col-md-6"><div className="border-bottom py-3 d-flex justify-content-between gap-3"><span className="text-muted">Số điện thoại:</span><strong className="text-end">{user.phone || '—'}</strong></div></div>
                    <div className="col-md-6"><div className="border-bottom py-3 d-flex justify-content-between gap-3"><span className="text-muted">Email:</span><strong className="text-end text-break">{user.email || '—'}</strong></div></div>
                    <div className="col-md-6"><div className="border-bottom py-3 d-flex justify-content-between gap-3"><span className="text-muted">Ngày tạo tài khoản:</span><strong className="text-end">{formatDate(user.created_at || user.createdAt)}</strong></div></div>
                    <div className="col-12"><div className="py-3"><div className="text-muted mb-2">Địa chỉ:</div><strong className="fw-medium">{defaultAddressText || 'Chưa có địa chỉ'}</strong></div></div>
                  </div>
                </div>
              </div>
            )}
          </section>
        </div>
      </div>

      <StoreFooter />

      {selectedOrder && (() => {
        const items = orderItems.filter((item) => item.order_id === selectedOrder.id);
        const events = orderHistory.filter((item) => item.order_id === selectedOrder.id);
        const voucher = vouchers.find((item) => item.code === selectedOrder.voucher_code);
        return (
          <div className="modal d-block" role="dialog" aria-modal="true" style={{ background: 'rgba(0,0,0,.5)', zIndex: 1080 }} onClick={() => setSelectedOrder(null)}>
            <div className="modal-dialog modal-dialog-centered modal-lg modal-dialog-scrollable" onClick={(event) => event.stopPropagation()}>
              <div className="modal-content border-0 rounded-4">
                <div className="modal-header">
                  <div><h2 className="h5 modal-title fw-bold">Chi tiết đơn hàng</h2><span className="text-primary">{selectedOrder.order_code}</span></div>
                  <button className="btn-close" onClick={() => setSelectedOrder(null)} aria-label="Đóng" />
                </div>
                <div className="modal-body">
                  <div className="row g-3 mb-4">
                    <div className="col-md-6"><div className="p-3 bg-light rounded-3 h-100"><div className="small text-muted">Người nhận</div><strong>{selectedOrder.customer_name}</strong><div>{selectedOrder.customer_phone}</div><div>{selectedOrder.customer_email}</div><div className="mt-2">{selectedOrder.shipping_address}</div></div></div>
                    <div className="col-md-6"><div className="p-3 bg-light rounded-3 h-100"><div className="small text-muted">Trạng thái đơn hàng</div><span className={`badge ${ORDER_STATUS_BADGES[selectedOrder.status]}`}>{ORDER_STATUS_LABELS[selectedOrder.status]}</span><div className="small text-muted mt-2">Tạo {formatOrderDate(selectedOrder.created_at)} · Cập nhật {formatOrderDate(selectedOrder.updated_at)}</div></div></div>
                  </div>
                  <h3 className="h6 fw-bold">Sản phẩm</h3>
                  <div className="list-group mb-4">{items.map((item) => <div key={item.id} className="list-group-item d-flex align-items-center gap-3"><img src={item.product_image} alt={item.product_name} width="56" height="56" className="object-fit-contain" /><div className="flex-grow-1"><strong>{item.product_name}</strong><small className="d-block text-muted">{item.sku} · {item.variant_name || '—'} · SL {item.quantity}</small><small className="text-muted">IMEI: {item.imei || '—'}</small></div><strong>{formatMoney(item.total_price)}</strong></div>)}</div>
                  <div className="row g-4">
                    <div className="col-md-6"><h3 className="h6 fw-bold">Thanh toán</h3><div>{PAYMENT_METHOD_LABELS[selectedOrder.payment_method] || selectedOrder.payment_method} · {PAYMENT_STATUS_LABELS[selectedOrder.payment_status] || selectedOrder.payment_status}</div><div className="mt-2">Voucher: {voucher ? `${voucher.code} — ${voucher.title}` : 'Không áp dụng'}</div><div className="small text-muted mt-2">Ghi chú: {selectedOrder.note || '—'}</div></div>
                    <div className="col-md-6"><div className="d-flex justify-content-between"><span>Tổng tiền hàng</span><span>{formatMoney(selectedOrder.total_amount)}</span></div><div className="d-flex justify-content-between text-success"><span>Giảm giá</span><span>− {formatMoney(selectedOrder.discount_amount)}</span></div><div className="d-flex justify-content-between border-top mt-2 pt-2 fw-bold"><span>Thành tiền</span><span className="text-danger">{formatMoney(selectedOrder.final_amount)}</span></div></div>
                  </div>
                  <h3 className="h6 fw-bold mt-4">Lịch sử trạng thái</h3>
                  {events.map((event) => <div className="border-start border-3 ps-3 py-1 mb-2" key={event.id}><strong>{ORDER_STATUS_LABELS[event.current_status] || event.current_status}</strong><small className="d-block text-muted">{formatOrderDate(event.created_at)} · {event.changed_by}</small><small>{event.reason}</small></div>)}
                </div>
              </div>
            </div>
          </div>
        );
      })()}

      {showProfileModal && (
        <div className="modal d-block account-profile-drawer-overlay" role="dialog" aria-modal="true" style={{ background: 'rgba(0,0,0,.5)', zIndex: 1080 }} onClick={() => setShowProfileModal(false)}>
          <div className="modal-dialog account-profile-drawer m-0 h-100" onClick={(event) => event.stopPropagation()}>
            <div className="modal-content border-0 rounded-4">
              <form onSubmit={saveProfile}>
                <div className="modal-header"><h2 className="h5 modal-title fw-bold mb-0">Cập nhật thông tin cá nhân</h2><button type="button" className="btn-close" onClick={() => setShowProfileModal(false)} aria-label="Đóng" /></div>
                <div className="modal-body"><div className="row g-3">
                  <div className="col-md-6"><label className="form-label" htmlFor="profile-full-name">Họ và tên</label><input id="profile-full-name" className="form-control" value={profileForm.full_name} onChange={(event) => setProfileForm((current) => ({ ...current, full_name: event.target.value }))} required /></div>
                  <div className="col-md-6"><label className="form-label" htmlFor="profile-phone">Số điện thoại</label><input id="profile-phone" type="tel" className="form-control" value={profileForm.phone} onChange={(event) => setProfileForm((current) => ({ ...current, phone: event.target.value }))} /></div>
                  <div className="col-12">
                    <label className="form-label" htmlFor="profile-email">Email</label>
                    <input
                        id="profile-email"
                        type="email"
                        className="form-control bg-light"
                        value={profileForm.email}
                        readOnly
                        onFocus={() => setShowEmailNotice(true)}
                        onBlur={() => setShowEmailNotice(false)}
                        aria-describedby="profile-email-notice"
                    />
                    {showEmailNotice && (
                        <small id="profile-email-notice" className="text-danger" role="status">
                          Email đăng nhập hiện không thể thay đổi.
                        </small>
                    )}
                  </div>
                  <div className="col-12"><hr className="my-1" /><h3 className="h6 fw-bold mb-0">Địa chỉ</h3></div>
                  <SearchableAddressSelect id="profile-province" label="Tỉnh / Thành phố" placeholder="Chọn tỉnh / thành phố" searchPlaceholder="Tìm tỉnh / thành phố..." value={profileForm.provinceCode} options={LEGACY_PROVINCES} onChange={(provinceCode) => setProfileForm((current) => ({ ...current, provinceCode, districtCode: '', wardCode: '' }))} />
                  <SearchableAddressSelect id="profile-district" label="Quận / Huyện" placeholder="Chọn quận / huyện" searchPlaceholder="Tìm quận / huyện..." value={profileForm.districtCode} options={getDistrictsByProvinceCode(profileForm.provinceCode)} disabled={!profileForm.provinceCode} onChange={(districtCode) => setProfileForm((current) => ({ ...current, districtCode, wardCode: '' }))} />
                  <SearchableAddressSelect id="profile-ward" label="Phường / Xã" placeholder="Chọn phường / xã" searchPlaceholder="Tìm phường / xã..." value={profileForm.wardCode} options={getWardsByDistrictCode(profileForm.districtCode)} disabled={!profileForm.districtCode} onChange={(wardCode) => setProfileForm((current) => ({ ...current, wardCode }))} />
                  <div className="col-md-6"><label className="form-label" htmlFor="profile-street">Địa chỉ cụ thể</label><input id="profile-street" className="form-control" placeholder="Số nhà, tên đường..." value={profileForm.street} onChange={(event) => setProfileForm((current) => ({ ...current, street: event.target.value }))} /></div>
                  {profileError && <div className="col-12"><div className="alert alert-danger py-2 mb-0">{profileError}</div></div>}
                </div></div>
                <div className="modal-footer"><button type="button" className="btn btn-light rounded-pill px-4" onClick={() => setShowProfileModal(false)}>Hủy</button><button
                    type="submit"
                    className="btn btn-danger rounded-pill px-4"
                    disabled={isSavingProfile}
                >
                  {isSavingProfile ? 'Đang lưu...' : 'Lưu thay đổi'}
                </button>
                </div>
              </form>
            </div>
          </div>
        </div>
      )}

    </main>
  );
}





