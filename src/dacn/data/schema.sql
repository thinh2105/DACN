-- MiniMart schema v6: multiple inventory counts in the same month.
-- Schema only; no customer records, passwords or DROP statements.

CREATE TABLE IF NOT EXISTS `app_metadata` (
  `id` int NOT NULL,
  `schema_version` int NOT NULL,
  `sequence_value` bigint NOT NULL DEFAULT '100',
  `revision` bigint NOT NULL DEFAULT '0',
  `initialized` tinyint(1) NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `san_pham` (
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `nhom_hang` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `gia_ban` bigint NOT NULL,
  `so_luong` int NOT NULL,
  `dang_ban` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`ma_san_pham`),
  CONSTRAINT `ck_sp_gia` CHECK ((`gia_ban` between 0 and 1000000000)),
  CONSTRAINT `ck_sp_sl` CHECK ((`so_luong` between 0 and 1000000))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `khuyen_mai` (
  `ma_khuyen_mai` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_khuyen_mai` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `loai_khuyen_mai` enum('BUY_X_GET_Y','AMOUNT_OFF','PERCENT_OFF') COLLATE utf8mb4_unicode_ci NOT NULL,
  `so_luong_mua` int NOT NULL DEFAULT '1',
  `so_luong_tang` int NOT NULL DEFAULT '0',
  `gia_tri` bigint NOT NULL DEFAULT '0',
  `ngay_bat_dau` date NOT NULL,
  `ngay_ket_thuc` date NOT NULL,
  `hoat_dong` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`ma_khuyen_mai`),
  KEY `idx_km_san_pham_ngay` (`ma_san_pham`,`ngay_bat_dau`,`ngay_ket_thuc`),
  CONSTRAINT `fk_km_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_km_gia_tri` CHECK ((`so_luong_mua` between 1 and 1000000) and (
    (`loai_khuyen_mai` = 'BUY_X_GET_Y' and `so_luong_tang` between 1 and 1000000 and `gia_tri` = 0) or
    (`loai_khuyen_mai` = 'AMOUNT_OFF' and `so_luong_tang` = 0 and `gia_tri` between 1 and 9000000000000000) or
    (`loai_khuyen_mai` = 'PERCENT_OFF' and `so_luong_tang` = 0 and `gia_tri` between 1 and 100))),
  CONSTRAINT `ck_km_ngay` CHECK ((`ngay_bat_dau` <= `ngay_ket_thuc`))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `khach_hang` (
  `ma_khach_hang` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ho_ten` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dien_thoai` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dia_chi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `diem_thuong` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`ma_khach_hang`),
  UNIQUE KEY `dien_thoai` (`dien_thoai`),
  CONSTRAINT `ck_kh_diem` CHECK ((`diem_thuong` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `nha_cung_cap` (
  `ma_nha_cung_cap` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nha_cung_cap` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dien_thoai` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `dia_chi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`ma_nha_cung_cap`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `nhan_vien` (
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ho_ten` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_dang_nhap` varchar(40) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password_salt` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password_hash` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL,
  `vai_tro` enum('MANAGER','CASHIER','WAREHOUSE','ACCOUNTANT') COLLATE utf8mb4_unicode_ci NOT NULL,
  `hoat_dong` tinyint(1) NOT NULL DEFAULT '1',
  PRIMARY KEY (`ma_nhan_vien`),
  UNIQUE KEY `ten_dang_nhap` (`ten_dang_nhap`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `hoa_don` (
  `ma_hoa_don` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian` datetime(6) NOT NULL,
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nhan_vien` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_khach_hang` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `ten_khach_hang` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `phuong_thuc` enum('CASH','TRANSFER','CARD') COLLATE utf8mb4_unicode_ci NOT NULL,
  `tien_khach_dua` bigint NOT NULL,
  `tong_tien` bigint NOT NULL,
  `giam_gia` bigint NOT NULL DEFAULT '0',
  `diem_da_dung` bigint NOT NULL DEFAULT '0',
  `diem_tich_luy` bigint NOT NULL DEFAULT '0',
  `diem_sau_giao_dich` bigint NOT NULL DEFAULT '0',
  `giam_khuyen_mai` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`ma_hoa_don`),
  KEY `fk_hd_kh` (`ma_khach_hang`),
  KEY `idx_hd_thoi_gian` (`thoi_gian`),
  KEY `idx_hd_nv_ngay` (`ma_nhan_vien`,`thoi_gian`),
  CONSTRAINT `fk_hd_kh` FOREIGN KEY (`ma_khach_hang`) REFERENCES `khach_hang` (`ma_khach_hang`),
  CONSTRAINT `fk_hd_nv` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `nhan_vien` (`ma_nhan_vien`),
  CONSTRAINT `ck_hd_tien` CHECK (((`tong_tien` >= 0) and (`tien_khach_dua` >= `tong_tien`))),
  CONSTRAINT `ck_hd_uu_dai` CHECK (((`giam_gia` >= 0) and (`diem_da_dung` >= 0) and (`diem_tich_luy` >= 0) and (`diem_sau_giao_dich` >= 0))),
  CONSTRAINT `ck_hd_km` CHECK ((`giam_khuyen_mai` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_hoa_don` (
  `ma_hoa_don` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_gia` bigint NOT NULL,
  `so_luong` int NOT NULL,
  `so_luong_tang` int NOT NULL DEFAULT '0',
  `giam_khuyen_mai` bigint NOT NULL DEFAULT '0',
  `ten_khuyen_mai` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_hoa_don`,`thu_tu`),
  UNIQUE KEY `uq_cthd_sp` (`ma_hoa_don`,`ma_san_pham`),
  KEY `fk_cthd_sp` (`ma_san_pham`),
  CONSTRAINT `fk_cthd_hd` FOREIGN KEY (`ma_hoa_don`) REFERENCES `hoa_don` (`ma_hoa_don`) ON DELETE CASCADE,
  CONSTRAINT `fk_cthd_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_cthd_gia` CHECK ((`don_gia` >= 0)),
  CONSTRAINT `ck_cthd_sl` CHECK ((`so_luong` > 0)),
  CONSTRAINT `ck_cthd_km` CHECK ((`so_luong_tang` between 0 and 1000000) and (`giam_khuyen_mai` between 0 and (`don_gia` * (`so_luong` + `so_luong_tang`))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `hoa_don_tam` (
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_khach_hang` varchar(30) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`ma_nhan_vien`),
  KEY `fk_hdt_kh` (`ma_khach_hang`),
  CONSTRAINT `fk_hdt_kh` FOREIGN KEY (`ma_khach_hang`) REFERENCES `khach_hang` (`ma_khach_hang`),
  CONSTRAINT `fk_hdt_nv` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `nhan_vien` (`ma_nhan_vien`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_hoa_don_tam` (
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_gia` bigint NOT NULL,
  `so_luong` int NOT NULL,
  `so_luong_tang` int NOT NULL DEFAULT '0',
  `giam_khuyen_mai` bigint NOT NULL DEFAULT '0',
  `ten_khuyen_mai` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_nhan_vien`,`thu_tu`),
  UNIQUE KEY `uq_cthdt_sp` (`ma_nhan_vien`,`ma_san_pham`),
  KEY `fk_cthdt_sp` (`ma_san_pham`),
  CONSTRAINT `fk_cthdt_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `fk_cthdt_tam` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `hoa_don_tam` (`ma_nhan_vien`) ON DELETE CASCADE,
  CONSTRAINT `ck_cthdt_gia` CHECK ((`don_gia` >= 0)),
  CONSTRAINT `ck_cthdt_sl` CHECK ((`so_luong` > 0)),
  CONSTRAINT `ck_cthdt_km` CHECK ((`so_luong_tang` between 0 and 1000000) and (`giam_khuyen_mai` between 0 and (`don_gia` * (`so_luong` + `so_luong_tang`))))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `phieu_nhap` (
  `ma_phieu_nhap` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian` datetime(6) NOT NULL,
  `ma_nha_cung_cap` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nha_cung_cap` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nhan_vien` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `tong_tien` bigint NOT NULL,
  PRIMARY KEY (`ma_phieu_nhap`),
  KEY `fk_pn_ncc` (`ma_nha_cung_cap`),
  KEY `idx_pn_thoi_gian` (`thoi_gian`),
  CONSTRAINT `fk_pn_ncc` FOREIGN KEY (`ma_nha_cung_cap`) REFERENCES `nha_cung_cap` (`ma_nha_cung_cap`),
  CONSTRAINT `ck_pn_tien` CHECK ((`tong_tien` >= 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_phieu_nhap` (
  `ma_phieu_nhap` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `so_luong` int NOT NULL,
  `gia_nhap` bigint NOT NULL,
  PRIMARY KEY (`ma_phieu_nhap`,`thu_tu`),
  KEY `fk_ctpn_sp` (`ma_san_pham`),
  CONSTRAINT `fk_ctpn_pn` FOREIGN KEY (`ma_phieu_nhap`) REFERENCES `phieu_nhap` (`ma_phieu_nhap`) ON DELETE CASCADE,
  CONSTRAINT `fk_ctpn_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_ctpn_gia` CHECK ((`gia_nhap` >= 0)),
  CONSTRAINT `ck_ctpn_sl` CHECK ((`so_luong` > 0))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `kiem_ke` (
  `ma_kiem_ke` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian` datetime(6) NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `so_luong_truoc` int NOT NULL,
  `so_luong_thuc_te` int NOT NULL,
  `ten_nhan_vien` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ghi_chu` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`ma_kiem_ke`),
  KEY `fk_kk_sp` (`ma_san_pham`),
  KEY `idx_kk_thoi_gian` (`thoi_gian`),
  CONSTRAINT `fk_kk_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_kk_sl` CHECK (((`so_luong_truoc` >= 0) and (`so_luong_thuc_te` >= 0)))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `dot_kiem_ke` (
  `ma_dot_kiem_ke` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ky_kiem_ke` char(7) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian_bat_dau` datetime(6) NOT NULL,
  `thoi_gian_hoan_tat` datetime(6) DEFAULT NULL,
  `nguoi_bat_dau` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `nguoi_hoan_tat` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_dot_kiem_ke`),
  KEY `idx_dkk_bat_dau` (`thoi_gian_bat_dau`),
  CONSTRAINT `ck_dkk_thoi_gian` CHECK (`thoi_gian_hoan_tat` IS NULL OR `thoi_gian_hoan_tat` >= `thoi_gian_bat_dau`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_dot_kiem_ke` (
  `ma_dot_kiem_ke` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `nhom_hang` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `gia_ban` bigint NOT NULL,
  `so_luong_he_thong` int NOT NULL,
  `so_luong_thuc_te` int DEFAULT NULL,
  `nguoi_kiem_ke` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `thoi_gian_kiem_ke` datetime(6) DEFAULT NULL,
  `ghi_chu` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  PRIMARY KEY (`ma_dot_kiem_ke`,`ma_san_pham`),
  UNIQUE KEY `uq_ctdkk_thu_tu` (`ma_dot_kiem_ke`,`thu_tu`),
  KEY `fk_ctdkk_sp` (`ma_san_pham`),
  CONSTRAINT `fk_ctdkk_dkk` FOREIGN KEY (`ma_dot_kiem_ke`) REFERENCES `dot_kiem_ke` (`ma_dot_kiem_ke`),
  CONSTRAINT `fk_ctdkk_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_ctdkk_gia` CHECK (`gia_ban` BETWEEN 0 AND 1000000000),
  CONSTRAINT `ck_ctdkk_truoc` CHECK (`so_luong_he_thong` BETWEEN 0 AND 1000000),
  CONSTRAINT `ck_ctdkk_thuc_te` CHECK (`so_luong_thuc_te` IS NULL OR `so_luong_thuc_te` BETWEEN 0 AND 1000000),
  CONSTRAINT `ck_ctdkk_thu_tu` CHECK (`thu_tu` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `ca_ban_hang` (
  `ma_ca` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_nhan_vien` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ten_nhan_vien` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thoi_gian_mo` datetime(6) NOT NULL,
  `thoi_gian_dong` datetime(6) DEFAULT NULL,
  `tien_dau_ca` bigint NOT NULL,
  `tien_dem_thuc_te` bigint DEFAULT NULL,
  `ghi_chu` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '',
  `quay_dang_mo` tinyint GENERATED ALWAYS AS (CASE WHEN `thoi_gian_dong` IS NULL THEN 1 ELSE NULL END) STORED,
  PRIMARY KEY (`ma_ca`),
  UNIQUE KEY `uq_ca_mot_quay_dang_mo` (`quay_dang_mo`),
  KEY `idx_ca_nhan_vien` (`ma_nhan_vien`,`thoi_gian_mo`),
  CONSTRAINT `fk_ca_nv` FOREIGN KEY (`ma_nhan_vien`) REFERENCES `nhan_vien` (`ma_nhan_vien`),
  CONSTRAINT `ck_ca_tien` CHECK (`tien_dau_ca` BETWEEN 0 AND 9000000000000000 AND (`tien_dem_thuc_te` IS NULL OR `tien_dem_thuc_te` BETWEEN 0 AND 9000000000000000)),
  CONSTRAINT `ck_ca_dong` CHECK ((`thoi_gian_dong` IS NULL AND `tien_dem_thuc_te` IS NULL) OR (`thoi_gian_dong` IS NOT NULL AND `thoi_gian_dong` >= `thoi_gian_mo` AND `tien_dem_thuc_te` IS NOT NULL))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `hoa_don_ca` (
  `ma_ca` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_hoa_don` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  PRIMARY KEY (`ma_hoa_don`),
  UNIQUE KEY `uq_hdc_thu_tu` (`ma_ca`,`thu_tu`),
  CONSTRAINT `fk_hdc_ca` FOREIGN KEY (`ma_ca`) REFERENCES `ca_ban_hang` (`ma_ca`),
  CONSTRAINT `fk_hdc_hd` FOREIGN KEY (`ma_hoa_don`) REFERENCES `hoa_don` (`ma_hoa_don`),
  CONSTRAINT `ck_hdc_thu_tu` CHECK (`thu_tu` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `chi_tiet_ca_ban_hang` (
  `ma_ca` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ma_san_pham` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `thu_tu` int NOT NULL,
  `ten_san_pham` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `nhom_hang` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `don_vi` varchar(200) COLLATE utf8mb4_unicode_ci NOT NULL,
  `ton_dau_ca` int NOT NULL,
  `ton_cuoi_ca` int NOT NULL,
  `so_luong_ban` bigint NOT NULL DEFAULT 0,
  `so_luong_tang` bigint NOT NULL DEFAULT 0,
  `doanh_thu` bigint NOT NULL DEFAULT 0,
  PRIMARY KEY (`ma_ca`,`ma_san_pham`),
  UNIQUE KEY `uq_ctca_thu_tu` (`ma_ca`,`thu_tu`),
  CONSTRAINT `fk_ctca_ca` FOREIGN KEY (`ma_ca`) REFERENCES `ca_ban_hang` (`ma_ca`),
  CONSTRAINT `fk_ctca_sp` FOREIGN KEY (`ma_san_pham`) REFERENCES `san_pham` (`ma_san_pham`),
  CONSTRAINT `ck_ctca_sl` CHECK (`ton_dau_ca` BETWEEN 0 AND 1000000 AND `ton_cuoi_ca` BETWEEN 0 AND 1000000 AND `so_luong_ban` >= 0 AND `so_luong_tang` >= 0),
  CONSTRAINT `ck_ctca_tien` CHECK (`doanh_thu` BETWEEN 0 AND 9000000000000000),
  CONSTRAINT `ck_ctca_thu_tu` CHECK (`thu_tu` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO app_metadata (id, schema_version) VALUES (1, 6);
