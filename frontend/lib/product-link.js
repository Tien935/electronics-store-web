const API_BASE_URL =
  process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080";

export function normalizeProductText(value) {
  return String(value ?? "")
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, " ")
    .trim();
}

export async function fetchCatalogProducts(signal) {
  try {
    const res = await fetch(`${API_BASE_URL}/api/products`, { signal });
    if (!res.ok) return [];
    const data = await res.json();
    if (!Array.isArray(data)) return [];
    return data.map((p) => ({
      ...p,
      product_id: p.id,
      price_vnd: Number(p.price ?? p.price_vnd ?? 0),
      image_url: p.imageUrl ?? p.image_url ?? "",
      brand: p.brandName ?? p.brand ?? "",
      category: p.categoryName ?? p.category ?? "",
    }));
  } catch {
    return [];
  }
}

export function findMatchingCatalogProduct(products, target) {
  if (!Array.isArray(products) || products.length === 0 || !target) return null;

  const rawId =
    typeof target === "object"
      ? (target.product_id ?? target.productId ?? target.id)
      : target;
  if (rawId !== undefined && rawId !== null && rawId !== "" && !Number.isNaN(Number(rawId))) {
    const byId = products.find((p) => Number(p.id) === Number(rawId));
    if (byId) return byId;
  }

  const rawSku = typeof target === "object" ? target.sku : null;
  if (rawSku) {
    const skuNorm = normalizeProductText(rawSku);
    const bySku = products.find((p) => normalizeProductText(p.sku) === skuNorm);
    if (bySku) return bySku;
  }

  const rawName = typeof target === "object" ? target.name : String(target);
  const slugHint = typeof target === "object" && typeof target.id === "string" ? target.id : "";
  const queryNorm = normalizeProductText(rawName || slugHint);
  if (!queryNorm) return null;

  const exact = products.find((p) => normalizeProductText(p.name) === queryNorm);
  if (exact) return exact;

  const queryTokens = queryNorm.split(" ").filter((t) => t.length >= 2);
  let best = null;
  let bestScore = 0;

  for (const p of products) {
    const nameNorm = normalizeProductText(p.name);
    if (!nameNorm) continue;

    let score = 0;
    if (nameNorm.includes(queryNorm) || queryNorm.includes(nameNorm)) {
      score = 100 + Math.min(nameNorm.length, queryNorm.length);
    } else if (queryTokens.length > 0) {
      let matched = 0;
      for (const token of queryTokens) {
        if (nameNorm.includes(token)) matched += 1;
      }
      if (matched > 0) {
        score = matched * 15 - Math.abs(nameNorm.split(" ").length - queryTokens.length);
      }
    }

    if (score > bestScore) {
      bestScore = score;
      best = p;
    }
  }

  return bestScore >= 30 ? best : null;
}

export function resolveCatalogProduct(item, dbProducts) {
  if (!item) return null;
  const matched = findMatchingCatalogProduct(dbProducts, item);
  if (!matched) return item;
  return {
    ...item,
    id: matched.id,
    product_id: matched.id,
    sku: matched.sku || item.sku,
    name: matched.name || item.name,
    price_vnd: matched.price_vnd || item.price_vnd,
    image_url: matched.image_url || item.image_url,
    from_database: true,
  };
}

export function getProductDetailHref(product) {
  if (!product) return "/products";

  const candidateId = product.product_id ?? product.productId ?? product.id;
  if (
    candidateId !== undefined &&
    candidateId !== null &&
    candidateId !== "" &&
    !Number.isNaN(Number(candidateId))
  ) {
    return `/product?id=${Number(candidateId)}`;
  }

  return product.name
    ? `/products?q=${encodeURIComponent(String(product.name))}`
    : "/products";
}
