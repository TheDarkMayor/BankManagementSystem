import React from "react";

export default function BankLogo({ size = 36 }) {
  return (
    <div className="brand-icon" style={{ width: size, height: size }} aria-hidden="true">
      <svg
        width={size}
        height={size}
        viewBox="0 0 36 36"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
      >
        <defs>
          <linearGradient id="springwellGrad" x1="0" y1="0" x2="36" y2="36" gradientUnits="userSpaceOnUse">
            <stop offset="0%" stopColor="#1D4ED8" />
            <stop offset="100%" stopColor="#059669" />
          </linearGradient>
        </defs>
        <rect width="36" height="36" rx="9" fill="url(#springwellGrad)" />
        {/* Classical bank pediment */}
        <path d="M18 7.5L27.5 12.5H8.5L18 7.5Z" fill="#FFFFFF" />
        {/* Three security pillars */}
        <rect x="11" y="14.5" width="2.6" height="8.5" rx="0.8" fill="#FFFFFF" fillOpacity="0.92" />
        <rect x="16.7" y="14.5" width="2.6" height="8.5" rx="0.8" fill="#FFFFFF" />
        <rect x="22.4" y="14.5" width="2.6" height="8.5" rx="0.8" fill="#FFFFFF" fillOpacity="0.92" />
        {/* Springwell flowing wave base */}
        <path
          d="M8.5 26.2C11.2 24.4 14.3 24.4 18 26.2C21.7 28.0 24.8 28.0 27.5 26.2"
          stroke="#A7F3D0"
          strokeWidth="2.2"
          strokeLinecap="round"
        />
      </svg>
    </div>
  );
}
