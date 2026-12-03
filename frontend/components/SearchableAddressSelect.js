'use client';

import { useState } from 'react';

const normalizeSearchText = (value) => String(value || '').normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'D').toLocaleLowerCase('vi');

export default function SearchableAddressSelect({ id, label, placeholder, searchPlaceholder, value, options, disabled = false, onChange }) {
  const [open, setOpen] = useState(false);
  const [query, setQuery] = useState('');
  const selected = options.find((option) => option.code === value);
  const filteredOptions = options.filter((option) => normalizeSearchText(option.name).includes(normalizeSearchText(query)));

  return (
    <div className="col-md-6">
      <label className="form-label" htmlFor={id}>{label}</label>
      <div className="position-relative" onBlur={(event) => { if (!event.currentTarget.contains(event.relatedTarget)) setOpen(false); }}>
        <button id={id} type="button" className="form-select text-start" disabled={disabled} aria-expanded={open} aria-haspopup="listbox" onClick={() => { setOpen((current) => !current); setQuery(''); }}>
          {selected?.name || placeholder}
        </button>
        {open && !disabled && <div className="position-absolute top-100 start-0 w-100 bg-white border rounded-3 shadow mt-1 p-2" style={{ zIndex: 20 }}>
          <input type="search" className="form-control form-control-sm mb-2" autoFocus placeholder={searchPlaceholder} value={query} onChange={(event) => setQuery(event.target.value)} aria-label={searchPlaceholder} />
          <div role="listbox" aria-label={label} style={{ maxHeight: 230, overflowY: 'auto' }}>
            {filteredOptions.length ? filteredOptions.map((option) => <button key={option.code} type="button" role="option" aria-selected={option.code === value} className={`btn btn-sm w-100 text-start rounded-2 ${option.code === value ? 'btn-danger' : 'btn-light'} mb-1`} onMouseDown={(event) => event.preventDefault()} onClick={() => { onChange(option.code); setOpen(false); setQuery(''); }}>{option.name}</button>) : <div className="small text-muted text-center py-3">Không tìm thấy kết quả</div>}
          </div>
        </div>}
      </div>
    </div>
  );
}
