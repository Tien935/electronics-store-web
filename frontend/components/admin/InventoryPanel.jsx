'use client';

import { useEffect, useMemo, useState } from 'react';

const API_BASE_URL = process.env.NEXT_PUBLIC_API_BASE_URL || 'http://localhost:8080';
const MAX_QUANTITY = 2147483647;

async function readApiError(response) {
  try {
    const data = await response.json();
    return data.message || data.detail || data.error || `Lỗi HTTP ${response.status}`;
  } catch {
    return `Lỗi HTTP ${response.status}`;
  }
}

export default function InventoryPanel({ products }) {
  const [stocks, setStocks] = useState([]);
  const [loading, setLoading] = useState(true);
  const [loadFailed, setLoadFailed] = useState(false);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [amounts, setAmounts] = useState({});
  const [inputErrors, setInputErrors] = useState({});
  const [editingProductIds, setEditingProductIds] = useState({});
  const [busyProductId, setBusyProductId] = useState(null);

  useEffect(() => {
    const token = localStorage.getItem('accessToken');
    const controller = new AbortController();

    if (!token) {
      setError('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.');
      setLoadFailed(true);
      setLoading(false);
      return () => controller.abort();
    }

    async function loadStocks() {
      try {
        const response = await fetch(`${API_BASE_URL}/api/admin/stocks`, {
          headers: { Authorization: `Bearer ${token}` },
          signal: controller.signal,
        });

        if (!response.ok) throw new Error(await readApiError(response));
        const data = await response.json();
        if (!controller.signal.aborted) setStocks(data);
      } catch (loadError) {
        if (!controller.signal.aborted) {
          setLoadFailed(true);
          setError(loadError.message || 'Không thể tải dữ liệu tồn kho.');
        }
      } finally {
        if (!controller.signal.aborted) setLoading(false);
      }
    }

    loadStocks();
    return () => controller.abort();
  }, []);

  const rows = useMemo(() => {
    const stockById = new Map(stocks.map((stock) => [Number(stock.productId), stock]));
    const productIds = new Set(products.map((product) => Number(product.id)));
    const productRows = products.map((product) => ({
      productId: Number(product.id),
      product,
      stock: stockById.get(Number(product.id)) || null,
    }));
    const orphanRows = stocks
      .filter((stock) => !productIds.has(Number(stock.productId)))
      .map((stock) => ({ productId: Number(stock.productId), product: null, stock }));

    return [...productRows, ...orphanRows];
  }, [products, stocks]);

  async function saveStock(productId, existingStock) {
    const rawAmount = String(amounts[productId] ?? '').trim();
    const validFormat = existingStock
      ? /^-?(0|[1-9]\d*)$/.test(rawAmount)
      : /^(0|[1-9]\d*)$/.test(rawAmount);
    const amount = Number(rawAmount);

    if (!validFormat || !Number.isSafeInteger(amount) ||
        amount > MAX_QUANTITY || amount < -MAX_QUANTITY ||
        (existingStock && amount === 0)) {
      const message = /^-?0\d+/.test(rawAmount)
          ? 'Số lượng không được bắt đầu bằng 0. Ví dụ: nhập 10 thay vì 010.'
          : existingStock
              ? 'Vui lòng nhập số nguyên khác 0 để điều chỉnh tồn kho.'
              : 'Vui lòng nhập số nguyên không âm làm tồn kho ban đầu.';

      setInputErrors((current) => ({ ...current, [productId]: message }));
      return;
    }

    const token = localStorage.getItem('accessToken');
    if (!token) {
      setError('Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.');
      return;
    }

    setBusyProductId(productId);
    setError('');
    setNotice('');

    try {
      const url = existingStock
        ? `${API_BASE_URL}/api/admin/stocks/${productId}/adjust`
        : `${API_BASE_URL}/api/admin/stocks`;
      const response = await fetch(url, {
        method: existingStock ? 'PATCH' : 'POST',
        headers: {
          Authorization: `Bearer ${token}`,
          'Content-Type': 'application/json',
        },
        body: JSON.stringify(existingStock
          ? { change: amount }
          : { productId, quantityOnHand: amount }),
      });

      if (!response.ok) throw new Error(await readApiError(response));
      const updatedStock = await response.json();
      setStocks((current) => [
        ...current.filter((stock) => Number(stock.productId) !== productId),
        updatedStock,
      ]);
      setAmounts((current) => ({ ...current, [productId]: '' }));
      setEditingProductIds((current) => ({ ...current, [productId]: false }));
      setNotice(existingStock ? 'Đã điều chỉnh tồn kho.' : 'Đã khởi tạo tồn kho.');
    } catch (saveError) {
      setError(saveError.message || 'Không thể lưu tồn kho.');
    } finally {
      setBusyProductId(null);
    }
  }

  return (
    <div className="card border-0 shadow-sm rounded-3 bg-white mb-4">
      <div className="card-header bg-white py-3 border-bottom">
        <h5 className="fw-bold mb-1"><i className="bi bi-boxes me-2 text-primary"></i>Tồn kho sản phẩm</h5>
        <small className="text-muted">Số có thể bán = số thực có − số đã giữ cho đơn hàng.</small>
      </div>
      <div className="card-body">
        {error && <div className="alert alert-danger" role="alert">{error}</div>}
        {notice && <div className="alert alert-success" role="status">{notice}</div>}
        {loading ? (
          <p className="text-muted mb-0">Đang tải tồn kho...</p>
        ) : loadFailed ? (
          <p className="text-muted mb-0">Không thể tải danh sách tồn kho. Hãy kiểm tra dịch vụ và tải lại trang.</p>
        ) : rows.length === 0 ? (
          <p className="text-muted mb-0">Chưa có sản phẩm để quản lý tồn kho.</p>
        ) : (
          <div className="table-responsive">
            <table className="table table-hover align-middle">
              <thead className="table-light">
                <tr>
                  <th>ID</th>
                  <th>Sản phẩm</th>
                  <th className="text-end">Thực có</th>
                  <th className="text-end">Đã giữ</th>
                  <th className="text-end">Có thể bán</th>
                  <th>Cập nhật</th>
                  <th style={{ minWidth: '220px' }}>Thao tác</th>
                </tr>
              </thead>
              <tbody>
                {rows.map(({ productId, product, stock }) => {
                  const canCreate = product?.status === 'ACTIVE';
                  const disabled = busyProductId !== null || (!stock && !canCreate);
                  return (
                    <tr key={productId}>
                      <td>{productId}</td>
                      <td>
                        <div className="fw-semibold">{product?.name || `Sản phẩm #${productId}`}</div>
                        <small className="text-muted">{product?.sku || 'Không có thông tin Catalog'}</small>
                      </td>
                      <td className="text-end">{stock ? stock.quantityOnHand : '—'}</td>
                      <td className="text-end">{stock ? stock.reservedQuantity : '—'}</td>
                      <td className="text-end fw-bold">{stock ? stock.availableQuantity : '—'}</td>
                      <td className="small text-muted">
                        {stock?.updatedAt ? new Date(stock.updatedAt).toLocaleString('vi-VN') : '—'}
                      </td>
                      <td>
                        <div className="d-flex gap-2">
                          <input
                            type="number"
                            step="1"
                            min={stock ? undefined : 0}
                            className="form-control form-control-sm"
                            aria-label={stock ? `Điều chỉnh tồn kho sản phẩm ${productId}` : `Tồn kho ban đầu sản phẩm ${productId}`}
                            placeholder={stock ? '5 hoặc -3' : 'Ban đầu'}
                            value={amounts[productId] ?? ''}
                            disabled={disabled}
                            onChange={(event) => {
                              const value = event.target.value;
                              setAmounts((current) => ({ ...current, [productId]: value }));
                              setInputErrors((current) => ({ ...current, [productId]: '' }));
                            }}
                            onBlur={(event) => {
                              if (!stock) return;

                              const value = String(amounts[productId] ?? '').trim();

                              // Bấm nút Xác nhận của chính hàng này: để onClick xử lý.
                              if (event.relatedTarget?.dataset.stockConfirmId === String(productId)) {
                                return;
                              }

                              // Ô trống: không hỏi, nút tự trở về “Điều chỉnh”.
                              if (!value) return;

                              // Dữ liệu sai: hiện lỗi dưới ô nhập, không mở hộp xác nhận.
                              const amount = Number(value);
                              if (
                                  !/^-?(0|[1-9]\d*)$/.test(value) ||
                                  !Number.isSafeInteger(amount) ||
                                  amount === 0 ||
                                  Math.abs(amount) > MAX_QUANTITY
                              ) {
                                saveStock(productId, stock);
                                return;
                              }

                              if (window.confirm(`Xác nhận điều chỉnh tồn kho ${value} sản phẩm?`)) {
                                saveStock(productId, stock);
                              }
                            }}
                          />
                          <button
                              data-stock-confirm-id={productId}
                              type="button"
                              className="btn btn-primary btn-sm text-nowrap"
                              disabled={disabled}
                              onClick={() => saveStock(productId, stock)}
                          >
                            {busyProductId === productId
                                ? 'Đang lưu...'
                                : stock
                                    ? String(amounts[productId] ?? '').trim()
                                        ? 'Xác nhận'
                                        : 'Điều chỉnh'
                                    : 'Khởi tạo'}
                          </button>
                        </div>

                        {inputErrors[productId] && (
                            <small className="text-danger d-block mt-1" role="alert">
                              {inputErrors[productId]}
                            </small>
                        )}

                        {!stock && !canCreate && (
                            <small className="text-muted">
                              Chỉ khởi tạo cho sản phẩm ACTIVE
                            </small>
                        )}

                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
}
