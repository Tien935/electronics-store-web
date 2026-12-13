// Shared labels for real orders returned by Order Service.
export const ORDER_STATUS_LABELS = {
  PENDING: 'Chờ xác nhận', CONFIRMED: 'Đã xác nhận', PROCESSING: 'Đang xử lý',
  SHIPPING: 'Đang giao', DELIVERED: 'Đã giao', CANCELLED: 'Đã hủy', REFUNDED: 'Đã hoàn tiền',
};

export const ORDER_STATUS_BADGES = {
  PENDING: 'bg-warning-subtle text-warning-emphasis', CONFIRMED: 'bg-primary-subtle text-primary',
  PROCESSING: 'bg-info-subtle text-info-emphasis', SHIPPING: 'bg-info-subtle text-info-emphasis',
  DELIVERED: 'bg-success-subtle text-success', CANCELLED: 'bg-danger-subtle text-danger',
  REFUNDED: 'bg-secondary-subtle text-secondary',
};

export const PAYMENT_STATUS_LABELS = {
  UNPAID: 'Chưa thanh toán', PAID: 'Đã thanh toán', REFUNDED: 'Đã hoàn tiền',
};

export const PAYMENT_METHOD_LABELS = {
  COD: 'Thanh toán khi nhận hàng', QR: 'Thanh toán qua mã QR',
  VNPAY: 'VNPay', MOMO: 'MoMo', BANK_TRANSFER: 'Chuyển khoản',
};

export const formatOrderDate = (value) => value
    ? new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'short' }).format(new Date(value))
    : '—';

// Compatibility for pages that still import the old fixture names. No demo
// records are returned or written to localStorage.
export const DEMO_ORDERS = [];
export const DEMO_ORDER_ITEMS = [];
export const DEMO_ORDER_STATUS_HISTORY = [];
export const DEMO_VOUCHERS = [];
export const getOrderItems = () => [];
export const getOrderHistory = () => [];
export const getVoucherByCode = () => null;
export const loadDemoOrderData = () => ({ orders: [], items: [], history: [], vouchers: [] });
export const saveDemoOrderData = () => {};
export const isFirstOrderEligible = (orders, user) =>
    !orders.some((order) => Number(order.user_id ?? order.userId) === Number(user?.id)
        && order.status !== 'CANCELLED');
export const createDemoOrder = () => {
  throw new Error('Đơn hàng mẫu đã được tắt. Hãy đặt hàng qua Order Service.');
};
