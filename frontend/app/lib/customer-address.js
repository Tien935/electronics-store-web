const addressKey = (user) => `techmart-demo-addresses-${user?.id ?? user?.email ?? 'guest'}`;

export const loadCustomerAddress = (user) => {
  if (typeof window === 'undefined' || !user) return null;
  try {
    const saved = JSON.parse(localStorage.getItem(addressKey(user)) || 'null');
    if (Array.isArray(saved)) return saved.find((item) => item.isDefault) || saved[0] || null;
    return saved && typeof saved === 'object' ? saved : null;
  } catch {
    return null;
  }
};

export const saveCustomerAddress = (user, address) => {
  if (typeof window === 'undefined' || !user) return;
  const key = addressKey(user);
  if (!address) {
    localStorage.removeItem(key);
    return;
  }
  localStorage.setItem(key, JSON.stringify({ ...address, isDefault: true }));
};

export const formatCustomerAddress = (address) => address
  ? [address.street, address.ward, address.district, address.province].filter(Boolean).join(', ')
  : '';
