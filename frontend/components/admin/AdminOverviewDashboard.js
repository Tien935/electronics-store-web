import { useState } from 'react';
import styles from './AdminOverviewDashboard.module.css';
import { ORDER_STATUS_BADGES, ORDER_STATUS_LABELS, formatOrderDate } from '../../app/lib/demo-orders';

const STATUS_COLORS = {
  PENDING: '#ffc107', CONFIRMED: '#0d6efd', PROCESSING: '#0dcaf0', SHIPPING: '#20c997',
  DELIVERED: '#198754', CANCELLED: '#dc3545', REFUNDED: '#6c757d',
};
const safeDate = (value) => value ? new Date(String(value).replace(' ', 'T')) : null;
const formatMoney = (value) => `${Number(value || 0).toLocaleString('vi-VN')}₫`;
const csvCell = (value) => {
  const text = String(value ?? '');
  const safeText = /^[=+\-@\t\r]/.test(text) ? `'${text}` : text;
  return `"${safeText.replaceAll('"', '""')}"`;
};
const formatAxisMoney = (value) => {
  const amount = Number(value || 0);
  if (amount >= 1000000000) return `${(amount / 1000000000).toLocaleString('vi-VN', { maximumFractionDigits: 1 })} tỷ`;
  if (amount >= 1000000) return `${(amount / 1000000).toLocaleString('vi-VN', { maximumFractionDigits: 1 })} tr`;
  if (amount >= 1000) return `${(amount / 1000).toLocaleString('vi-VN', { maximumFractionDigits: 0 })} nghìn`;
  return Math.round(amount).toLocaleString('vi-VN');
};

function getChartMaximum(value) {
  const target = value > 0 ? value : 5000000;
  const roughStep = target / 4;
  const magnitude = 10 ** Math.floor(Math.log10(roughStep));
  const normalized = roughStep / magnitude;
  const niceFactor = normalized <= 1 ? 1 : normalized <= 2 ? 2 : normalized <= 5 ? 5 : 10;
  return niceFactor * magnitude * 4;
}

function getRevenueData(orders, selectedMonth, selectedYear) {
  const paidOrders = orders.filter((order) => order.payment_status === 'PAID' && !['CANCELLED', 'REFUNDED'].includes(order.status));
  const daysInMonth = new Date(selectedYear, selectedMonth + 1, 0).getDate();
  return Array.from({ length: daysInMonth }, (_, index) => {
    const day = index + 1;
    const amount = paidOrders.reduce((sum, order) => {
      const date = safeDate(order.created_at);
      return date && date.getFullYear() === selectedYear && date.getMonth() === selectedMonth && date.getDate() === day
        ? sum + Number(order.final_amount || 0)
        : sum;
    }, 0);
    return { key: `day-${day}`, label: String(day), amount };
  });
}

function RevenueChart({ data }) {
  const max = getChartMaximum(Math.max(0, ...data.map((item) => item.amount)));
  const plotTop = 35;
  const plotBottom = 230;
  const plotHeight = plotBottom - plotTop;
  const plotLeft = 72;
  const plotRight = 840;
  const xFor = (index) => plotLeft + (data.length > 1 ? index * ((plotRight - plotLeft) / (data.length - 1)) : 0);
  const yFor = (amount) => plotBottom - (amount / max) * plotHeight;
  const points = data.map((item, index) => ({ x: xFor(index), y: yFor(item.amount), ...item }));
  const linePath = points.reduce((path, point, index) => {
    if (index === 0) return `M ${point.x},${point.y}`;
    const previous = points[index - 1];
    const segmentWidth = point.x - previous.x;
    // Keep Bezier control points between the endpoints so zero values stay on the baseline.
    const control1 = { x: previous.x + segmentWidth / 3, y: previous.y };
    const control2 = { x: point.x - segmentWidth / 3, y: point.y };
    return `${path} C ${control1.x},${control1.y} ${control2.x},${control2.y} ${point.x},${point.y}`;
  }, '');
  const areaPath = `${linePath} L ${points[points.length - 1].x},${plotBottom} L ${points[0].x},${plotBottom} Z`;

  return <div className={styles.chartScroll}><svg className={styles.chart} viewBox="0 0 860 280" role="img" aria-label="Revenue by day in selected month">
    {[0, 1, 2, 3, 4].map((tick) => {
      const ratio = tick / 4;
      const y = plotBottom - ratio * plotHeight;
      return <g key={tick}><line x1={plotLeft} x2={plotRight} y1={y} y2={y} className={styles.gridLine} /><text x="62" y={y + 4} textAnchor="end" className={styles.axisLabel}>{formatAxisMoney(max * ratio)}</text></g>;
    })}
    <path d={areaPath} className={styles.chartArea} />
    <path d={linePath} className={styles.chartLine} />
    {points.map((point) => <g key={point.key}>{point.amount > 0 && <circle cx={point.x} cy={point.y} r="4" className={styles.chartDot}><title>{`${point.label}: ${formatMoney(point.amount)}`}</title></circle>}<text x={point.x} y="258" textAnchor="middle" className={styles.axisLabel}>{point.label}</text></g>)}
  </svg></div>;
}

function BestSellingProducts({ items = [], orders = [], products = [], onViewProduct }) {
  const productsById = new Map(products.map((product) => [String(product.id), product]));
  const paidOrderIds = new Set(orders.filter((order) => order.payment_status === 'PAID' && !['CANCELLED', 'REFUNDED'].includes(order.status)).map((order) => order.id));
  const grouped = new Map();
  items.forEach((item) => {
    if (!paidOrderIds.has(item.order_id)) return;
    const key = item.product_id ?? item.sku ?? item.product_name;
    const product = productsById.get(String(item.product_id));
    const current = grouped.get(key) || { id: key, productId: item.product_id, name: product?.name || item.product_name || item.sku || 'Sản phẩm', sku: product?.sku || item.sku, image: product?.image_url || item.product_image, quantity: 0, revenue: 0 };
    current.quantity += Number(item.quantity || 0);
    current.revenue += Number(item.total_price || 0);
    grouped.set(key, current);
  });
  const bestSellers = [...grouped.values()].sort((a, b) => b.quantity - a.quantity || b.revenue - a.revenue).slice(0, 5);
  const maxQuantity = Math.max(1, ...bestSellers.map((item) => item.quantity));

  return <div className="d-flex flex-column gap-3">
    {bestSellers.length ? bestSellers.map((item, index) => <div className="d-flex align-items-center gap-3" key={item.id}>
      <span className={`rounded-circle d-inline-flex align-items-center justify-content-center fw-bold ${index === 0 ? 'bg-warning-subtle text-warning-emphasis' : 'bg-light text-secondary'}`} style={{ width: 30, height: 30, flex: '0 0 30px' }}>{index + 1}</span>
      {item.image && <img src={item.image} alt={item.name} width="42" height="42" className="rounded border bg-white" style={{ objectFit: 'contain' }} />}
      <div className="flex-grow-1 min-w-0">
        <div className="d-flex justify-content-between align-items-start gap-2"><strong className="small text-truncate">{item.name}</strong><span className="small text-nowrap fw-semibold">{item.quantity} đã bán</span></div>
        <div className="small text-muted mb-1">{item.sku || '—'} · {formatMoney(item.revenue)}</div>
        <div className="progress" style={{ height: 5 }}><div className="progress-bar bg-primary" role="progressbar" style={{ width: `${(item.quantity / maxQuantity) * 100}%` }} aria-valuenow={item.quantity} aria-valuemin="0" aria-valuemax={maxQuantity} /></div>
      </div>
      {onViewProduct && <button type="button" className="btn btn-sm btn-outline-primary text-nowrap" onClick={() => onViewProduct(item)}>Xem chi tiết</button>}
    </div>) : <p className="small text-muted mb-0">Chưa có sản phẩm trong đơn đã thanh toán.</p>}
  </div>;
}

function Metric({ icon, tone, label, value, onClick }) {
  const Card = onClick ? 'button' : 'div';
  return <Card type={onClick ? 'button' : undefined} onClick={onClick} className={`card ${styles.metricCard} ${onClick ? styles.clickable : ''}`}>
    <div className="card-body d-flex align-items-center"><div className={`${styles.metricIcon} ${tone}`}><i className={`bi ${icon}`} /></div><div className="ms-3"><p className="h6 mb-1 text-muted">{label}</p><div className="h3 mb-0">{value}</div></div></div>
  </Card>;
}

export default function AdminOverviewDashboard({ products = [], categories = [], brands = [], users = [], orders = [], orderItems = [], onViewOrders, onViewProducts, onViewProduct }) {
  const latestPaidOrderDate = orders
    .filter((order) => order.payment_status === 'PAID' && !['CANCELLED', 'REFUNDED'].includes(order.status))
    .map((order) => safeDate(order.created_at))
    .filter(Boolean)
    .sort((a, b) => b - a)[0];
  const initialRevenueDate = latestPaidOrderDate || new Date();
  const [revenueMonth, setRevenueMonth] = useState(initialRevenueDate.getMonth());
  const [revenueYear, setRevenueYear] = useState(initialRevenueDate.getFullYear());
  const paidOrders = orders.filter((order) => order.payment_status === 'PAID' && !['CANCELLED', 'REFUNDED'].includes(order.status));
  const revenueTotal = paidOrders.reduce((sum, order) => sum + Number(order.final_amount || 0), 0);
  const activeProducts = products.filter((item) => item.status === 'ACTIVE').length;
  const revenueData = getRevenueData(orders, revenueMonth, revenueYear);
  const revenueYears = [...new Set([new Date().getFullYear(), ...orders.map((order) => safeDate(order.created_at)?.getFullYear()).filter(Boolean)])].sort((a, b) => b - a);
  const selectedMonthLabel = new Date(revenueYear, revenueMonth, 1).toLocaleDateString('vi-VN', { month: 'long' });
  const statusData = Object.entries(ORDER_STATUS_LABELS).map(([status, label]) => ({ status, label, count: orders.filter((order) => order.status === status).length }));
  const statusTotal = statusData.reduce((sum, item) => sum + item.count, 0);
  let angle = 0;
  const segments = statusData.filter((item) => item.count > 0).map((item) => {
    const start = angle;
    angle += statusTotal ? item.count / statusTotal * 100 : 0;
    return `${STATUS_COLORS[item.status]} ${start}% ${angle}%`;
  });
  const donutStyle = { background: segments.length ? `conic-gradient(${segments.join(', ')})` : '#e9ecef' };
  const recentOrders = [...orders].sort((a, b) => (safeDate(b.created_at)?.getTime() || 0) - (safeDate(a.created_at)?.getTime() || 0)).slice(0, 5);
  const exportSalesReport = () => {
    const eligibleOrders = new Map(orders
      .filter((order) => order.payment_status === 'PAID' && !['CANCELLED', 'REFUNDED'].includes(order.status))
      .map((order) => [order.id, order]));
    const groupedSales = new Map();
    const itemsByOrder = new Map();

    orderItems.forEach((item) => {
      if (!eligibleOrders.has(item.order_id)) return;
      const orderLines = itemsByOrder.get(item.order_id) || [];
      orderLines.push(item);
      itemsByOrder.set(item.order_id, orderLines);
    });

    eligibleOrders.forEach((order) => {
      const soldItems = itemsByOrder.get(order.id) || [];
      const orderGross = soldItems.reduce((sum, item) => {
        const quantity = Number(item.quantity || 0);
        return sum + Number(item.total_price ?? (Number(item.unit_price || 0) * quantity));
      }, 0);
      const orderDiscount = Math.min(Math.max(0, Number(order.discount_amount || 0)), orderGross);
      let allocatedDiscount = 0;

      soldItems.forEach((item, index) => {
        const soldAt = safeDate(order.created_at);
        if (!soldAt) return;

        const date = `${soldAt.getFullYear()}-${String(soldAt.getMonth() + 1).padStart(2, '0')}-${String(soldAt.getDate()).padStart(2, '0')}`;
        const sku = item.sku || '';
        const productName = item.product_name || 'Sản phẩm';
        const quantity = Number(item.quantity || 0);
        const gross = Number(item.total_price ?? (Number(item.unit_price || 0) * quantity));
        const lineDiscount = index === soldItems.length - 1
          ? orderDiscount - allocatedDiscount
          : orderGross > 0 ? Math.min(orderDiscount - allocatedDiscount, Math.round(orderDiscount * gross / orderGross)) : 0;
        allocatedDiscount += lineDiscount;
        const keyForProduct = `${date}::${item.product_id ?? sku ?? productName}`;
        const row = groupedSales.get(keyForProduct) || { date, sku, productName, quantity: 0, gross: 0, discount: 0, net: 0, orderIds: new Set() };
        row.quantity += quantity;
        row.gross += gross;
        row.discount += lineDiscount;
        row.net += Math.max(0, gross - lineDiscount);
        row.orderIds.add(order.id);
        groupedSales.set(keyForProduct, row);
      });
    });

    const csvRows = [
      ['Ngày bán', 'Mã sản phẩm (SKU)', 'Tên sản phẩm', 'Số lượng bán', 'Số đơn hàng', 'Tiền hàng trước giảm voucher (VND)', 'Tiền giảm voucher phân bổ (VND)', 'Tiền hàng sau giảm voucher (VND)'],
      ...[...groupedSales.values()]
        .sort((a, b) => a.date.localeCompare(b.date) || a.productName.localeCompare(b.productName, 'vi'))
        .map((row) => [row.date, row.sku, row.productName, row.quantity, row.orderIds.size, Math.round(row.gross), Math.round(row.discount), Math.round(row.net)]),
    ];
    const csv = `\uFEFF${csvRows.map((row) => row.map(csvCell).join(',')).join('\r\n')}`;
    const url = URL.createObjectURL(new Blob([csv], { type: 'text/csv;charset=utf-8;' }));
    const link = document.createElement('a');
    link.href = url;
    link.download = `bao-cao-ban-hang_${new Date().toISOString().slice(0, 10)}.csv`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  };
  return <div className={styles.dashboard}>
    <div className="d-flex flex-wrap justify-content-between align-items-center gap-2 mb-4"><h1 className="h3 mb-0">Dashboard</h1><button type="button" className="btn btn-outline-primary rounded-pill" onClick={exportSalesReport}><i className="bi bi-download me-2" />Xuất báo cáo bán hàng</button></div>
    <div className="row g-3 g-lg-4 mb-4">
      <div className="col-sm-6 col-xl-3"><Metric icon="bi-people" tone={styles.iconPrimary} label="Tài khoản" value={users.length} /></div>
      <div className="col-sm-6 col-xl-3"><Metric icon="bi-graph-up" tone={styles.iconSuccess} label="Doanh thu" value={formatMoney(revenueTotal)} /></div>
      <div className="col-sm-6 col-xl-3"><Metric icon="bi-bag-check" tone={styles.iconWarning} label="Đơn hàng" value={orders.length} onClick={onViewOrders} /></div>
      <div className="col-sm-6 col-xl-3"><Metric icon="bi-box-seam" tone={styles.iconInfo} label="Sản phẩm" value={products.length} onClick={onViewProducts} /></div>
    </div>
    <div className="row g-4 mb-4">
      <div className="col-12"><div className="card h-100"><div className="card-header d-flex flex-wrap justify-content-between align-items-center gap-2"><h2 className="h5 mb-0">Biểu đồ doanh thu</h2><div className="d-flex align-items-center flex-wrap gap-2"><select className="form-select form-select-sm w-auto" value={revenueMonth} onChange={(event) => setRevenueMonth(Number(event.target.value))} aria-label="Chọn tháng">{Array.from({ length: 12 }, (_, month) => <option key={month} value={month}>{`Tháng ${month + 1}`}</option>)}</select><select className="form-select form-select-sm w-auto" value={revenueYear} onChange={(event) => setRevenueYear(Number(event.target.value))} aria-label="Chọn năm">{revenueYears.map((year) => <option key={year} value={year}>{year}</option>)}</select></div></div><div className="card-body"><p className="small text-muted mb-2">Doanh thu {selectedMonthLabel} {revenueYear}, theo từng ngày</p><RevenueChart data={revenueData} />{revenueData.every((item) => item.amount === 0) && <p className="small text-muted text-center mb-0">Chưa có đơn hàng đã thanh toán trong tháng này.</p>}</div></div></div>
    </div>
    <div className="row g-4 mb-4">
      <div className="col-lg-6"><div className="card h-100"><div className="card-header"><h2 className="h5 mb-0">Sản phẩm bán chạy</h2></div><div className="card-body"><BestSellingProducts items={orderItems} orders={orders} products={products} onViewProduct={onViewProduct} /></div></div></div>
      <div className="col-lg-6"><div className="card h-100"><div className="card-header"><h2 className="h5 mb-0">Phân loại đơn hàng</h2></div><div className="card-body d-flex align-items-center justify-content-center gap-4 flex-wrap"><div className={styles.donut} style={donutStyle}><span>{orders.length}</span></div><div className="small">{statusData.filter((item) => item.count > 0).map((item) => <div className="d-flex align-items-center gap-2 mb-2" key={item.status}><span className={styles.legendDot} style={{ backgroundColor: STATUS_COLORS[item.status] }} /><span>{item.label}</span><strong className="ms-auto">{item.count}</strong></div>)}{orders.length === 0 && <span className="text-muted">No orders available.</span>}</div></div></div></div>
    </div>
    <div className="row g-4 mb-4">
      <div className="col-lg-8"><div className="card h-100"><div className="card-header d-flex justify-content-between align-items-center"><h2 className="h5 mb-0">Đơn hàng gần đây</h2><button type="button" className="btn btn-sm btn-link" onClick={onViewOrders}>Xem tất cả</button></div><div className="table-responsive"><table className="table table-hover mb-0"><thead className="table-light"><tr><th>ID</th><th>Khách hàng</th><th>Số tiền</th><th>Trạng thái</th><th>Ngày</th></tr></thead><tbody>{recentOrders.length ? recentOrders.map((order) => <tr key={order.id}><td>{order.order_code}</td><td>{order.customer_name}</td><td className="text-nowrap">{formatMoney(order.final_amount)}</td><td><span className={`badge ${ORDER_STATUS_BADGES[order.status] || 'bg-secondary-subtle text-secondary'}`}>{ORDER_STATUS_LABELS[order.status] || order.status}</span></td><td className="text-nowrap">{formatOrderDate(order.created_at)}</td></tr>) : <tr><td colSpan="5" className="text-center text-muted py-4">Không có đơn hàng nào.</td></tr>}</tbody></table></div></div></div>
      <div className="col-lg-4"><div className="card h-100"><div className="card-header"><h2 className="h5 mb-0">Trạng thái</h2></div><div className="card-body d-flex flex-column justify-content-center gap-4">{[['Sản phẩm đang hoạt động', activeProducts, products.length], ['Danh mục đang hoạt động', categories.filter((item) => item.status === 'ACTIVE').length, categories.length], ['Thương hiệu đang hoạt động', brands.filter((item) => item.status === 'ACTIVE').length, brands.length]].map(([label, value, count]) => <div key={label}><div className="d-flex justify-content-between small mb-2"><span>{label}</span><strong>{value} / {count}</strong></div><div className="progress" style={{ height: 8 }}><div className="progress-bar" role="progressbar" style={{ width: `${count ? (value / count) * 100 : 0}%` }} aria-valuenow={value} aria-valuemin="0" aria-valuemax={count} /></div></div>)}</div></div></div>
    </div>
  </div>;
}
