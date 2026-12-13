'use client';

import Link from 'next/link';
import { useEffect, useState } from 'react';
import StoreHeader from '../../../components/StoreHeader';
import StoreFooter from '../../../components/StoreFooter';
import { ORDER_STATUS_LABELS, PAYMENT_METHOD_LABELS, PAYMENT_STATUS_LABELS } from '../../lib/demo-orders';

const API_BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || 'http://localhost:8080';

const formatPrice = (price) => new Intl.NumberFormat('vi-VN').format(Number(price) || 0) + '₫';
const formatDate = (value) => value ? new Intl.DateTimeFormat('vi-VN', { dateStyle: 'long', timeStyle: 'short' }).format(new Date(value)) : '—';

export default function CheckoutSuccessPage() {
    const [order, setOrder] = useState(null);
    const [orderItems, setOrderItems] = useState([]);
    const [ready, setReady] = useState(false);
    const [error, setError] = useState('');

    useEffect(() => {
        const controller = new AbortController();
        const loadOrder = async () => {
            const orderId = Number(new URLSearchParams(window.location.search).get('order_id'));
            const token = localStorage.getItem('accessToken');
            if (!Number.isInteger(orderId) || orderId < 1) {
                setError('Mã đơn hàng không hợp lệ.');
                setReady(true);
                return;
            }
            if (!token) {
                setError('Vui lòng đăng nhập để xem đơn hàng của bạn.');
                setReady(true);
                return;
            }
            try {
                const response = await fetch(`${API_BASE_URL}/api/orders/me`, {
                    headers: { Authorization: `Bearer ${token}` },
                    signal: controller.signal,
                });
                if (!response.ok) throw new Error(response.status === 401 || response.status === 403
                    ? 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.'
                    : 'Không thể tải đơn hàng. Vui lòng thử lại sau.');
                const result = await response.json();
                if (!Array.isArray(result.data)) throw new Error('Phản hồi đơn hàng không hợp lệ.');
                const found = result.data.find((item) => Number(item.id) === orderId);
                if (!found) throw new Error('Không tìm thấy đơn hàng này trong tài khoản của bạn.');
                setOrder({
                    ...found,
                    order_code: found.orderCode,
                    created_at: found.createdAt,
                    payment_method: found.paymentMethod,
                    payment_status: found.paymentStatus,
                    customer_name: found.customerName,
                    customer_phone: found.customerPhone,
                    customer_email: found.customerEmail,
                    shipping_address: found.shippingAddress,
                    final_amount: found.finalAmount,
                });
                setOrderItems((found.items || []).map((item) => ({
                    ...item,
                    product_name: item.productName,
                    product_image: item.productImage,
                    total_price: item.totalPrice,
                })));
            } catch (cause) {
                if (cause.name !== 'AbortError') setError(cause.message || 'Không thể tải đơn hàng.');
            } finally {
                if (!controller.signal.aborted) setReady(true);
            }
        };
        loadOrder();
        return () => controller.abort();
    }, []);

    return (
        <>
            <StoreHeader />
            <main className="checkout-success-page py-5 px-3">
                {!ready ? <div className="text-center text-secondary">Đang tải thông tin đơn hàng...</div> : !order ? (
                    <section className="success-card text-center p-5">
                        <i className="bi bi-receipt text-secondary" style={{ fontSize: 52 }} />
                        <h1 className="h4 fw-bold mt-3">Chưa hiển thị được đơn hàng</h1>
                        <p className="text-secondary">{error || 'Bạn có thể kiểm tra lại lịch sử đơn hàng trong tài khoản.'}</p>
                        <Link href="/account" className="btn btn-danger rounded-pill px-4">Về tài khoản</Link>
                    </section>
                ) : (
                    <section className="success-card p-4 p-md-5">
                        <div className="text-center mb-4">
                            <div className="success-check"><i className="bi bi-check-lg" /></div>
                            <h1 className="h3 fw-bold mt-3 mb-2">Đặt hàng thành công!</h1>
                            <p className="text-secondary mb-0">Đơn hàng của bạn đã được ghi nhận. Techmart sẽ sớm liên hệ xác nhận.</p>
                        </div>

                        <div className="order-success-summary mb-4">
                            <div><span>Mã đơn hàng</span><strong>{order.order_code}</strong></div>
                            <div><span>Ngày đặt</span><strong>{formatDate(order.created_at)}</strong></div>
                            <div><span>Trạng thái đơn</span><strong>{ORDER_STATUS_LABELS[order.status] || order.status}</strong></div>
                            <div><span>Thanh toán</span><strong>{PAYMENT_METHOD_LABELS[order.payment_method] || order.payment_method} · {PAYMENT_STATUS_LABELS[order.payment_status] || order.payment_status}</strong></div>
                        </div>

                        <div className="row g-4">
                            <div className="col-md-6">
                                <h2 className="h6 fw-bold">Thông tin người nhận</h2>
                                <div>{order.customer_name || '—'}</div>
                                <div className="text-secondary">{order.customer_phone || '—'}</div>
                                {order.customer_email && <div className="text-secondary">{order.customer_email}</div>}
                                <div className="text-secondary mt-2">{order.shipping_address || 'Chưa có địa chỉ'}</div>
                            </div>
                            <div className="col-md-6">
                                <h2 className="h6 fw-bold">Sản phẩm đã đặt</h2>
                                <div className="d-flex flex-column gap-3">
                                    {orderItems.map((item) => (
                                        <div key={item.id} className="d-flex align-items-center gap-3">
                                            {item.product_image && <img src={item.product_image} alt={item.product_name} width="52" height="52" className="rounded border p-1" style={{ objectFit: 'contain' }} />}
                                            <div className="flex-grow-1"><div className="fw-semibold">{item.product_name}</div><small className="text-secondary">Số lượng: {item.quantity}</small></div>
                                            <strong className="text-nowrap">{formatPrice(item.total_price)}</strong>
                                        </div>
                                    ))}
                                </div>
                            </div>
                        </div>

                        <div className="d-flex justify-content-between align-items-center border-top mt-4 pt-3">
                            <strong>Tổng thanh toán</strong><strong className="text-danger fs-4">{formatPrice(order.final_amount)}</strong>
                        </div>
                        <div className="d-flex flex-wrap justify-content-center gap-2 mt-4">
                            <Link href="/account" className="btn btn-outline-danger rounded-pill px-4">Về tài khoản</Link>
                            <Link href="/" className="btn btn-danger rounded-pill px-4">Tiếp tục mua sắm</Link>
                        </div>
                    </section>
                )}
            </main>
            <StoreFooter />
            <style jsx>{`
        .checkout-success-page { min-height: 55vh; background: #f3f4f6; display: flex; align-items: center; justify-content: center; }
        .success-card { width: min(100%, 1000px); margin: 0 auto; background: #fff; border-radius: 18px; box-shadow: 0 6px 24px rgba(20, 30, 45, .08); }
        .success-check { width: 68px; height: 68px; border-radius: 50%; display: grid; place-items: center; margin: 0 auto; background: #e8f7ed; color: #168444; font-size: 38px; }
        .order-success-summary { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; background: #f8f9fb; border-radius: 12px; padding: 18px; }
        .order-success-summary div { display: flex; flex-direction: column; gap: 3px; }
        .order-success-summary span { color: #6c757d; font-size: 13px; }
        .order-success-summary strong { overflow-wrap: anywhere; }
        @media (max-width: 575px) { .order-success-summary { grid-template-columns: 1fr; } }
      `}</style>
        </>
    );
}
