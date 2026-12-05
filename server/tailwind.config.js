/** @type {import('tailwindcss').Config} */
module.exports = {
  content: ["./web/templates/**/*.html"],
  darkMode: "media",
  theme: {
    extend: {
      fontFamily: {
        // 不引外部字体：优先系统字体，中文落到苹方 / 微软雅黑
        sans: [
          "Inter",
          "-apple-system",
          "PingFang SC",
          "Microsoft YaHei",
          "system-ui",
          "sans-serif",
        ],
      },
      colors: {
        // 品牌青绿：语义更贴近「安全 / 成长」
        brand: {
          50: "#F0FDFA",
          100: "#CCFBF1",
          200: "#99F6E4",
          300: "#5EEAD4",
          400: "#2DD4BF",
          500: "#14B8A6",
          600: "#0D9488",
          700: "#0F766E",
          800: "#115E59",
          900: "#134E4A",
          950: "#042F2E",
        },
        // 中性色：与品牌底色同一冷暖倾向，避免纯灰显脏
        slate: {
          50: "#F6F8F8",
          100: "#EEF2F1",
          200: "#E2E8E8",
          300: "#CBD5D3",
          400: "#94A3A0",
          500: "#64748B",
          600: "#52606D",
          700: "#3E4C52",
          800: "#2A363B",
          900: "#151F23",
          950: "#0B1215",
        },
      },
      borderRadius: {
        card: "16px",
        field: "12px",
        pill: "999px",
      },
      boxShadow: {
        // 只允许一层极轻的卡片投影
        card: "0 1px 2px rgba(15, 23, 42, .06)",
      },
    },
  },
  plugins: [],
};
