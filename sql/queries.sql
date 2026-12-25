-- Open in MySQL Workbench and run the query you need.
USE minimart_demo;

-- Product catalogue and stock
SELECT ma_san_pham, ten_san_pham, nhom_hang, don_vi, gia_ban, so_luong, dang_ban
FROM san_pham ORDER BY ma_san_pham;

-- Members (no employee password hashes)
SELECT ma_khach_hang, ho_ten, dien_thoai, dia_chi, diem_thuong FROM khach_hang;

-- Employees and roles
SELECT ma_nhan_vien, ho_ten, ten_dang_nhap, vai_tro, hoat_dong FROM nhan_vien;

-- Paid invoices
SELECT ma_hoa_don, thoi_gian, ten_nhan_vien, ten_khach_hang, phuong_thuc, tong_tien,
       giam_khuyen_mai, giam_gia, diem_da_dung, diem_tich_luy, diem_sau_giao_dich,
       tien_khach_dua, tien_khach_dua - tong_tien AS tien_thua
FROM hoa_don ORDER BY thoi_gian DESC;

-- Invoice detail and the original selling price
SELECT h.ma_hoa_don, h.thoi_gian, c.ma_san_pham, c.ten_san_pham,
       c.so_luong AS so_luong_mua, c.so_luong_tang, c.don_gia, c.ten_khuyen_mai, c.giam_khuyen_mai,
       (c.so_luong + c.so_luong_tang) * c.don_gia - c.giam_khuyen_mai AS thanh_tien
FROM hoa_don h JOIN chi_tiet_hoa_don c ON c.ma_hoa_don = h.ma_hoa_don
ORDER BY h.thoi_gian DESC, c.thu_tu;

-- Revenue by date
SELECT DATE(thoi_gian) AS ngay, COUNT(*) AS so_hoa_don, SUM(tong_tien) AS doanh_thu
FROM hoa_don GROUP BY DATE(thoi_gian) ORDER BY ngay DESC;

-- Best sellers: allocate net revenue proportionally, conserving each invoice total.
WITH dong_ban AS (
    SELECT c.*, h.tong_tien,
           SUM((c.so_luong + c.so_luong_tang) * c.don_gia - c.giam_khuyen_mai) OVER (PARTITION BY c.ma_hoa_don) AS tien_hang,
           SUM((c.so_luong + c.so_luong_tang) * c.don_gia - c.giam_khuyen_mai) OVER (PARTITION BY c.ma_hoa_don ORDER BY c.thu_tu
               ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) AS cong_don
    FROM chi_tiet_hoa_don c JOIN hoa_don h ON h.ma_hoa_don = c.ma_hoa_don
)
SELECT ma_san_pham, MAX(ten_san_pham) AS ten_san_pham, SUM(so_luong + so_luong_tang) AS so_luong_xuat,
       SUM(CASE WHEN tien_hang = 0 THEN 0 ELSE
           ((CAST(cong_don AS DECIMAL(65,0)) * tong_tien) DIV tien_hang)
           - ((CAST(cong_don - ((so_luong + so_luong_tang) * don_gia - giam_khuyen_mai) AS DECIMAL(65,0)) * tong_tien) DIV tien_hang)
       END) AS doanh_thu_sau_giam
FROM dong_ban GROUP BY ma_san_pham ORDER BY so_luong_xuat DESC, ma_san_pham;

-- Configured product promotions; one active overlapping date range per product is enforced by the application.
SELECT ma_khuyen_mai, ten_khuyen_mai, ma_san_pham, loai_khuyen_mai, so_luong_mua,
       so_luong_tang, gia_tri, ngay_bat_dau, ngay_ket_thuc, hoat_dong
FROM khuyen_mai ORDER BY ngay_bat_dau DESC, ma_khuyen_mai;

-- Member reward history: snapshots are retained on paid invoices.
SELECT ma_hoa_don, thoi_gian, ma_khach_hang, ten_khach_hang,
       diem_da_dung, giam_gia, diem_tich_luy, diem_sau_giao_dich, tong_tien
FROM hoa_don WHERE ma_khach_hang IS NOT NULL ORDER BY thoi_gian DESC;

-- Low stock
SELECT ma_san_pham, ten_san_pham, so_luong, don_vi
FROM san_pham WHERE dang_ban = TRUE AND so_luong <= 10 ORDER BY so_luong;

-- Goods receipt history
SELECT * FROM phieu_nhap ORDER BY thoi_gian DESC;

-- Stock check history
SELECT ma_kiem_ke, thoi_gian, ten_san_pham, so_luong_truoc, so_luong_thuc_te,
       so_luong_thuc_te - so_luong_truoc AS chenh_lech, ten_nhan_vien, ghi_chu
FROM kiem_ke ORDER BY thoi_gian DESC;

-- Monthly inventory progress and discrepancy totals. NULL actual means not yet counted.
SELECT d.ma_dot_kiem_ke, d.ky_kiem_ke, d.thoi_gian_bat_dau, d.thoi_gian_hoan_tat,
       COUNT(c.ma_san_pham) AS tong_mat_hang,
       COUNT(c.so_luong_thuc_te) AS da_dem,
       SUM(CASE WHEN c.so_luong_thuc_te <> c.so_luong_he_thong THEN 1 ELSE 0 END) AS mat_hang_chenh_lech,
       SUM(CASE WHEN c.so_luong_thuc_te < c.so_luong_he_thong
                THEN c.so_luong_he_thong - c.so_luong_thuc_te ELSE 0 END) AS tong_thieu,
       SUM(CASE WHEN c.so_luong_thuc_te > c.so_luong_he_thong
                THEN c.so_luong_thuc_te - c.so_luong_he_thong ELSE 0 END) AS tong_thua
FROM dot_kiem_ke d LEFT JOIN chi_tiet_dot_kiem_ke c ON c.ma_dot_kiem_ke = d.ma_dot_kiem_ke
GROUP BY d.ma_dot_kiem_ke, d.ky_kiem_ke, d.thoi_gian_bat_dau, d.thoi_gian_hoan_tat
ORDER BY d.thoi_gian_bat_dau DESC;

-- Per-product count: blank actual/difference remain NULL until an employee enters a count.
SELECT ma_dot_kiem_ke, ma_san_pham, ten_san_pham, don_vi,
       so_luong_he_thong, so_luong_thuc_te,
       so_luong_thuc_te - so_luong_he_thong AS chenh_lech,
       nguoi_kiem_ke, thoi_gian_kiem_ke, ghi_chu
FROM chi_tiet_dot_kiem_ke ORDER BY ma_dot_kiem_ke, thu_tu;

-- Register shift cash reconciliation. Revenue uses net invoice totals after change/rewards.
WITH tien_ca AS (
    SELECT a.ma_ca, COUNT(*) AS so_hoa_don, SUM(h.tong_tien) AS doanh_thu,
           SUM(CASE WHEN h.phuong_thuc = 'CASH' THEN h.tong_tien ELSE 0 END) AS thu_tien_mat,
           SUM(CASE WHEN h.phuong_thuc = 'TRANSFER' THEN h.tong_tien ELSE 0 END) AS thu_chuyen_khoan,
           SUM(CASE WHEN h.phuong_thuc = 'CARD' THEN h.tong_tien ELSE 0 END) AS thu_the
    FROM hoa_don_ca a JOIN hoa_don h ON h.ma_hoa_don = a.ma_hoa_don GROUP BY a.ma_ca
), hang_ca AS (
    SELECT a.ma_ca, SUM(c.so_luong) AS hang_ban, SUM(c.so_luong_tang) AS hang_tang
    FROM hoa_don_ca a JOIN chi_tiet_hoa_don c ON c.ma_hoa_don = a.ma_hoa_don GROUP BY a.ma_ca
)
SELECT d.ma_ca, d.ten_nhan_vien, d.thoi_gian_mo, d.thoi_gian_dong,
       COALESCE(t.so_hoa_don, 0) AS so_hoa_don,
       COALESCE(g.hang_ban, 0) AS hang_ban, COALESCE(g.hang_tang, 0) AS hang_tang,
       COALESCE(t.doanh_thu, 0) AS doanh_thu, COALESCE(t.thu_tien_mat, 0) AS thu_tien_mat,
       COALESCE(t.thu_chuyen_khoan, 0) AS thu_chuyen_khoan, COALESCE(t.thu_the, 0) AS thu_the,
       d.tien_dau_ca, d.tien_dau_ca + COALESCE(t.thu_tien_mat, 0) AS tien_quay_du_kien,
       d.tien_dem_thuc_te,
       d.tien_dem_thuc_te - d.tien_dau_ca - COALESCE(t.thu_tien_mat, 0) AS thua_thieu, d.ghi_chu
FROM ca_ban_hang d LEFT JOIN tien_ca t ON t.ma_ca = d.ma_ca LEFT JOIN hang_ca g ON g.ma_ca = d.ma_ca
ORDER BY d.thoi_gian_mo DESC;

-- Frozen goods/stock report for completed shifts; the application calculates live open-shift rows.
SELECT c.ma_ca, c.ma_san_pham, c.ten_san_pham, c.don_vi,
       c.ton_dau_ca, c.so_luong_ban, c.so_luong_tang, c.ton_cuoi_ca, c.doanh_thu
FROM chi_tiet_ca_ban_hang c JOIN ca_ban_hang d ON d.ma_ca = c.ma_ca
WHERE d.thoi_gian_dong IS NOT NULL ORDER BY d.thoi_gian_mo DESC, c.thu_tu;
