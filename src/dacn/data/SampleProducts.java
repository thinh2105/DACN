package dacn.data;

import dacn.model.Models.Product;
import java.util.List;

/** Additional demonstration catalogue. Prices are fictional examples, not current retail quotes. */
public final class SampleProducts {
    private SampleProducts() { }

    private static final List<Product> ADDITIONAL = List.of(
            // Sữa & đồ uống: SP017–SP022.
            item("SP017", "Sữa tươi TH true MILK không đường 1L", "Sữa & đồ uống", "Hộp", 36000, 80),
            item("SP018", "Sữa đậu nành Fami nguyên chất 200ml", "Sữa & đồ uống", "Hộp", 7000, 150),
            item("SP019", "Trà xanh Không Độ 455ml", "Sữa & đồ uống", "Chai", 11000, 110),
            item("SP020", "Nước cam ép Vfresh 1L", "Sữa & đồ uống", "Hộp", 42000, 45),
            item("SP021", "Nước khoáng Vĩnh Hảo 1,5L", "Sữa & đồ uống", "Chai", 12000, 95),
            item("SP022", "Nước tăng lực Sting dâu 330ml", "Sữa & đồ uống", "Lon", 11000, 120),

            // Bánh kẹo: SP023–SP028.
            item("SP023", "Bánh Choco Pie hộp 12 cái", "Bánh kẹo", "Hộp", 58000, 42),
            item("SP024", "Bánh quy bơ Danisa 200g", "Bánh kẹo", "Hộp", 75000, 30),
            item("SP025", "Kẹo dẻo Chupa Chups 90g", "Bánh kẹo", "Gói", 21000, 70),
            item("SP026", "Kẹo bạc hà Mentos 37g", "Bánh kẹo", "Cây", 8000, 140),
            item("SP027", "Snack khoai tây Lay's vị tự nhiên 52g", "Bánh kẹo", "Gói", 14000, 90),
            item("SP028", "Bánh gấu nhân kem sữa 200g", "Bánh kẹo", "Túi", 26000, 7),

            // Thực phẩm khô: SP029–SP034.
            item("SP029", "Gạo thơm lài túi 2kg", "Thực phẩm khô", "Túi", 42000, 60),
            item("SP030", "Bún khô Safoco 400g", "Thực phẩm khô", "Gói", 23000, 65),
            item("SP031", "Miến dong sợi nhỏ 500g", "Thực phẩm khô", "Gói", 38000, 38),
            item("SP032", "Nui xoắn Meizan 400g", "Thực phẩm khô", "Gói", 22000, 55),
            item("SP033", "Đậu xanh cà vỏ 500g", "Thực phẩm khô", "Túi", 32000, 44),
            item("SP034", "Yến mạch cán dẹt 500g", "Thực phẩm khô", "Túi", 49000, 28),

            // Gia vị: SP035–SP040.
            item("SP035", "Muối i-ốt Bạc Liêu 500g", "Gia vị", "Gói", 6000, 130),
            item("SP036", "Hạt nêm Knorr thịt thăn 400g", "Gia vị", "Gói", 41000, 74),
            item("SP037", "Nước tương Maggi đậm đặc 300ml", "Gia vị", "Chai", 24000, 68),
            item("SP038", "Tương ớt Cholimex 270g", "Gia vị", "Chai", 15000, 85),
            item("SP039", "Tiêu đen xay 50g", "Gia vị", "Hũ", 22000, 40),
            item("SP040", "Giấm gạo lên men 500ml", "Gia vị", "Chai", 18000, 32),

            // Thực phẩm tươi: SP041–SP046.
            item("SP041", "Trứng vịt hộp 10 quả", "Thực phẩm tươi", "Hộp", 39000, 25),
            item("SP042", "Đậu hũ non 300g", "Thực phẩm tươi", "Hộp", 12000, 48),
            item("SP043", "Ức gà tươi khay 500g", "Thực phẩm tươi", "Khay", 49000, 24),
            item("SP044", "Thịt ba rọi heo khay 500g", "Thực phẩm tươi", "Khay", 75000, 20),
            item("SP045", "Sữa chua uống men sống lốc 5 chai", "Thực phẩm tươi", "Lốc", 26000, 8),
            item("SP046", "Phô mai lát vị nguyên bản 200g", "Thực phẩm tươi", "Gói", 45000, 35),

            // Thực phẩm đông lạnh: SP047–SP052.
            item("SP047", "Cá viên đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 42000, 32),
            item("SP048", "Bò viên đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 55000, 27),
            item("SP049", "Há cảo tôm đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 68000, 26),
            item("SP050", "Chả giò thịt đông lạnh 400g", "Thực phẩm đông lạnh", "Gói", 48000, 38),
            item("SP051", "Khoai tây chiên đông lạnh 1kg", "Thực phẩm đông lạnh", "Túi", 65000, 0),
            item("SP052", "Kem vani hộp 450ml", "Thực phẩm đông lạnh", "Hộp", 52000, 44),

            // Rau củ: SP053–SP058.
            item("SP053", "Cà rốt túi 500g", "Rau củ", "Túi", 15000, 40),
            item("SP054", "Khoai tây túi 1kg", "Rau củ", "Túi", 32000, 35),
            item("SP055", "Cà chua khay 500g", "Rau củ", "Khay", 18000, 45),
            item("SP056", "Cải thìa túi 300g", "Rau củ", "Túi", 12000, 5),
            item("SP057", "Dưa leo túi 500g", "Rau củ", "Túi", 14000, 50),
            item("SP058", "Nấm kim châm gói 150g", "Rau củ", "Gói", 10000, 60),

            // Trái cây: SP059–SP064.
            item("SP059", "Táo đỏ túi 1kg", "Trái cây", "Túi", 65000, 30),
            item("SP060", "Cam sành túi 1kg", "Trái cây", "Túi", 32000, 45),
            item("SP061", "Chuối già hương túi 1kg", "Trái cây", "Túi", 25000, 38),
            item("SP062", "Nho xanh không hạt hộp 500g", "Trái cây", "Hộp", 72000, 22),
            item("SP063", "Thanh long ruột trắng túi 1kg", "Trái cây", "Túi", 28000, 0),
            item("SP064", "Ổi nữ hoàng túi 1kg", "Trái cây", "Túi", 30000, 34),

            // Gia dụng: SP065–SP070.
            item("SP065", "Nước giặt OMO cửa trước 2,3L", "Gia dụng", "Túi", 145000, 24),
            item("SP066", "Nước xả vải Comfort hương ban mai 1,8L", "Gia dụng", "Túi", 98000, 30),
            item("SP067", "Nước lau sàn Sunlight hương hoa 1L", "Gia dụng", "Chai", 35000, 42),
            item("SP068", "Túi rác tự phân hủy cỡ trung 3 cuộn", "Gia dụng", "Bộ", 28000, 65),
            item("SP069", "Giấy vệ sinh 10 cuộn", "Gia dụng", "Lốc", 45000, 55),
            item("SP070", "Miếng rửa chén hai mặt bộ 3 miếng", "Gia dụng", "Bộ", 12000, 90),

            // Chăm sóc cá nhân: SP071–SP076.
            item("SP071", "Dầu gội Clear bạc hà 340g", "Chăm sóc cá nhân", "Chai", 89000, 32),
            item("SP072", "Sữa tắm Lifebuoy bảo vệ da 500g", "Chăm sóc cá nhân", "Chai", 79000, 36),
            item("SP073", "Bàn chải đánh răng lông mềm", "Chăm sóc cá nhân", "Chiếc", 19000, 85),
            item("SP074", "Nước súc miệng Listerine 250ml", "Chăm sóc cá nhân", "Chai", 58000, 28),
            item("SP075", "Khẩu trang y tế hộp 50 cái", "Chăm sóc cá nhân", "Hộp", 35000, 72),
            item("SP076", "Bông tẩy trang túi 80 miếng", "Chăm sóc cá nhân", "Túi", 24000, 10),

            // Mẹ & bé: SP077–SP082.
            item("SP077", "Tã quần em bé cỡ M gói 40 miếng", "Mẹ & bé", "Gói", 185000, 26),
            item("SP078", "Tã quần em bé cỡ L gói 60 miếng", "Mẹ & bé", "Gói", 285000, 22),
            item("SP079", "Khăn ướt em bé không mùi 100 tờ", "Mẹ & bé", "Gói", 28000, 85),
            item("SP080", "Bột ăn dặm vị gạo sữa 200g", "Mẹ & bé", "Hộp", 59000, 34),
            item("SP081", "Bình sữa em bé 150ml", "Mẹ & bé", "Chiếc", 95000, 21),
            item("SP082", "Nước giặt quần áo em bé 800ml", "Mẹ & bé", "Chai", 68000, 6),

            // Văn phòng phẩm: SP083–SP088.
            item("SP083", "Bút bi Thiên Long mực xanh", "Văn phòng phẩm", "Cây", 5000, 200),
            item("SP084", "Bút chì gỗ 2B", "Văn phòng phẩm", "Cây", 4000, 180),
            item("SP085", "Vở học sinh 96 trang", "Văn phòng phẩm", "Cuốn", 9000, 150),
            item("SP086", "Gôm tẩy học sinh màu trắng", "Văn phòng phẩm", "Chiếc", 3000, 120),
            item("SP087", "Thước kẻ nhựa 20cm", "Văn phòng phẩm", "Chiếc", 5000, 110),
            item("SP088", "Giấy ghi chú 76 × 76mm", "Văn phòng phẩm", "Tập", 12000, 70),

            // Đồ dùng nhà bếp: SP089–SP094.
            item("SP089", "Màng bọc thực phẩm 30cm × 30m", "Đồ dùng nhà bếp", "Cuộn", 24000, 54),
            item("SP090", "Giấy bạc nướng thực phẩm 30cm × 5m", "Đồ dùng nhà bếp", "Cuộn", 27000, 40),
            item("SP091", "Túi khóa kéo đựng thực phẩm 20 túi", "Đồ dùng nhà bếp", "Hộp", 22000, 62),
            item("SP092", "Hộp bảo quản thực phẩm 1L", "Đồ dùng nhà bếp", "Hộp", 35000, 33),
            item("SP093", "Đũa tre dùng một lần 20 đôi", "Đồ dùng nhà bếp", "Gói", 12000, 95),
            item("SP094", "Găng tay chế biến thực phẩm 100 cái", "Đồ dùng nhà bếp", "Hộp", 18000, 0),

            // Thực phẩm ăn liền: SP095–SP100.
            item("SP095", "Cháo tươi thịt bằm túi 240g", "Thực phẩm ăn liền", "Túi", 19000, 58),
            item("SP096", "Phở bò ăn liền tô 70g", "Thực phẩm ăn liền", "Tô", 18000, 80),
            item("SP097", "Mì ly vị hải sản 67g", "Thực phẩm ăn liền", "Ly", 13000, 130),
            item("SP098", "Cá mòi sốt cà hộp 155g", "Thực phẩm ăn liền", "Hộp", 21000, 70),
            item("SP099", "Pate gan hộp 170g", "Thực phẩm ăn liền", "Hộp", 24000, 46),
            item("SP100", "Xúc xích tiệt trùng gói 5 cây", "Thực phẩm ăn liền", "Gói", 25000, 95),

            // Sữa & đồ uống: SP101–SP110.
            item("SP101", "Sữa tươi Vinamilk không đường 1L", "Sữa & đồ uống", "Hộp", 35000, 95),
            item("SP102", "Sữa tươi TH true MILK vị dâu 180ml", "Sữa & đồ uống", "Hộp", 8500, 140),
            item("SP103", "Sữa tươi Dutch Lady có đường 220ml", "Sữa & đồ uống", "Hộp", 9000, 125),
            item("SP104", "Sữa lúa mạch Milo uống liền 180ml", "Sữa & đồ uống", "Hộp", 8000, 160),
            item("SP105", "Sữa lúa mạch Ovaltine 180ml", "Sữa & đồ uống", "Hộp", 7500, 110),
            item("SP106", "Sữa hạt óc chó TH true NUT 180ml", "Sữa & đồ uống", "Hộp", 13000, 72),
            item("SP107", "Sữa đậu nành Vinasoy ít đường 1L", "Sữa & đồ uống", "Hộp", 23000, 64),
            item("SP108", "Sữa đặc Ông Thọ lon 380g", "Sữa & đồ uống", "Lon", 28000, 80),
            item("SP109", "Sữa đặc Ngôi Sao Phương Nam hộp 380g", "Sữa & đồ uống", "Hộp", 21000, 88),
            item("SP110", "Sữa gạo rang Hàn Quốc 500ml", "Sữa & đồ uống", "Chai", 24000, 48),

            // Nước giải khát: SP111–SP120.
            item("SP111", "Coca-Cola nguyên bản 330ml", "Nước giải khát", "Lon", 11000, 180),
            item("SP112", "Coca-Cola không đường 320ml", "Nước giải khát", "Lon", 11000, 130),
            item("SP113", "7Up chanh 330ml", "Nước giải khát", "Lon", 10000, 150),
            item("SP114", "Mirinda vị cam 330ml", "Nước giải khát", "Lon", 10000, 140),
            item("SP115", "Fanta vị soda kem 320ml", "Nước giải khát", "Lon", 10000, 100),
            item("SP116", "Nước tăng lực Red Bull 250ml", "Nước giải khát", "Lon", 13000, 120),
            item("SP117", "Nước uống thể thao Revive 500ml", "Nước giải khát", "Chai", 12000, 108),
            item("SP118", "Nước dừa Cocoxim nguyên chất 330ml", "Nước giải khát", "Hộp", 16000, 66),
            item("SP119", "Nước suối Aquafina 1,5L", "Nước giải khát", "Chai", 11000, 96),
            item("SP120", "Nước nha đam hạt chia 500ml", "Nước giải khát", "Chai", 14000, 8),

            // Trà & cà phê: SP121–SP130.
            item("SP121", "Cà phê hòa tan Nescafé 3in1 hộp 20 gói", "Trà & cà phê", "Hộp", 62000, 54),
            item("SP122", "Cà phê G7 đen hòa tan hộp 15 gói", "Trà & cà phê", "Hộp", 39000, 46),
            item("SP123", "Cà phê rang xay Trung Nguyên Sáng Tạo 1 340g", "Trà & cà phê", "Gói", 78000, 32),
            item("SP124", "Cà phê sữa Highlands lon 235ml", "Trà & cà phê", "Lon", 16000, 75),
            item("SP125", "Trà Lipton nhãn vàng hộp 25 túi lọc", "Trà & cà phê", "Hộp", 42000, 44),
            item("SP126", "Trà xanh Thái Nguyên túi 100g", "Trà & cà phê", "Túi", 39000, 30),
            item("SP127", "Trà hoa cúc hộp 20 túi lọc", "Trà & cà phê", "Hộp", 45000, 28),
            item("SP128", "Trà gừng hòa tan hộp 20 gói", "Trà & cà phê", "Hộp", 35000, 40),
            item("SP129", "Trà đào hòa tan Nestea hộp 16 gói", "Trà & cà phê", "Hộp", 38000, 52),
            item("SP130", "Bột ca cao nguyên chất 200g", "Trà & cà phê", "Hũ", 68000, 24),

            // Bánh kẹo: SP131–SP140.
            item("SP131", "Bánh quy Cosy Marie 288g", "Bánh kẹo", "Gói", 27000, 62),
            item("SP132", "Bánh quy AFC vị rau 200g", "Bánh kẹo", "Hộp", 32000, 56),
            item("SP133", "Bánh xốp Nabati phô mai 140g", "Bánh kẹo", "Gói", 19000, 95),
            item("SP134", "Bánh que Pocky vị dâu 40g", "Bánh kẹo", "Hộp", 18000, 84),
            item("SP135", "Bánh quy Ritz vị phô mai 118g", "Bánh kẹo", "Gói", 24000, 58),
            item("SP136", "Sô cô la KitKat thanh 35g", "Bánh kẹo", "Thanh", 17000, 100),
            item("SP137", "Sô cô la sữa Cadbury Dairy Milk 100g", "Bánh kẹo", "Thanh", 42000, 35),
            item("SP138", "Kẹo Alpenliebe caramel gói 120g", "Bánh kẹo", "Gói", 18000, 86),
            item("SP139", "Kẹo cao su Doublemint lọ 40 viên", "Bánh kẹo", "Lọ", 32000, 60),
            item("SP140", "Bánh gạo Ichi vị mật ong 180g", "Bánh kẹo", "Gói", 27000, 45),

            // Thực phẩm khô: SP141–SP150.
            item("SP141", "Gạo lứt đỏ Điện Biên 1kg", "Thực phẩm khô", "Túi", 39000, 45),
            item("SP142", "Gạo nếp cái hoa vàng 1kg", "Thực phẩm khô", "Túi", 38000, 42),
            item("SP143", "Bánh phở khô Vifon 500g", "Thực phẩm khô", "Gói", 26000, 70),
            item("SP144", "Mì trứng sợi nhỏ Safoco 500g", "Thực phẩm khô", "Gói", 28000, 64),
            item("SP145", "Mì Ý spaghetti số 5 500g", "Thực phẩm khô", "Gói", 36000, 50),
            item("SP146", "Bánh tráng gạo cuốn 22cm 300g", "Thực phẩm khô", "Gói", 22000, 80),
            item("SP147", "Bột gạo Tài Ký 400g", "Thực phẩm khô", "Gói", 19000, 48),
            item("SP148", "Bột năng Tài Ký 400g", "Thực phẩm khô", "Gói", 18000, 48),
            item("SP149", "Nấm hương khô túi 100g", "Thực phẩm khô", "Túi", 55000, 26),
            item("SP150", "Mộc nhĩ khô túi 100g", "Thực phẩm khô", "Túi", 23000, 32),

            // Gia vị: SP151–SP160.
            item("SP151", "Dầu đậu nành Simply 1L", "Gia vị", "Chai", 59000, 46),
            item("SP152", "Dầu mè nguyên chất 250ml", "Gia vị", "Chai", 47000, 30),
            item("SP153", "Nước mắm Phú Quốc 35 độ đạm 500ml", "Gia vị", "Chai", 65000, 38),
            item("SP154", "Nước tương Chinsu đậu nành 500ml", "Gia vị", "Chai", 25000, 62),
            item("SP155", "Bột ngọt Ajinomoto 400g", "Gia vị", "Gói", 35000, 76),
            item("SP156", "Bột canh i-ốt Hải Châu 200g", "Gia vị", "Gói", 6000, 120),
            item("SP157", "Sốt mayonnaise Aji-mayo 260g", "Gia vị", "Chai", 32000, 44),
            item("SP158", "Sốt cà chua Cholimex 270g", "Gia vị", "Chai", 16000, 58),
            item("SP159", "Sa tế tôm Thuận Phát 85g", "Gia vị", "Hũ", 14000, 40),
            item("SP160", "Đường phèn Biên Hòa 500g", "Gia vị", "Gói", 21000, 6),

            // Thực phẩm tươi: SP161–SP170.
            item("SP161", "Trứng gà ta hộp 6 quả", "Thực phẩm tươi", "Hộp", 28000, 40),
            item("SP162", "Đùi gà tươi khay 500g", "Thực phẩm tươi", "Khay", 48000, 24),
            item("SP163", "Thịt nạc vai heo khay 500g", "Thực phẩm tươi", "Khay", 65000, 22),
            item("SP164", "Sườn non heo khay 500g", "Thực phẩm tươi", "Khay", 85000, 20),
            item("SP165", "Thịt bò thái lát khay 250g", "Thực phẩm tươi", "Khay", 79000, 25),
            item("SP166", "Cá basa phi lê tươi khay 500g", "Thực phẩm tươi", "Khay", 46000, 28),
            item("SP167", "Cá thu cắt khúc khay 300g", "Thực phẩm tươi", "Khay", 62000, 24),
            item("SP168", "Chả lụa cây 500g", "Thực phẩm tươi", "Cây", 68000, 30),
            item("SP169", "Tôm thẻ tươi khay 500g", "Thực phẩm tươi", "Khay", 89000, 0),
            item("SP170", "Đậu hũ trắng gói 2 miếng", "Thực phẩm tươi", "Gói", 9000, 50),

            // Thực phẩm đông lạnh: SP171–SP180.
            item("SP171", "Tôm viên đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 48000, 32),
            item("SP172", "Chả cá thác lác đông lạnh 300g", "Thực phẩm đông lạnh", "Gói", 62000, 26),
            item("SP173", "Bánh bao nhân thịt đông lạnh 4 cái", "Thực phẩm đông lạnh", "Gói", 39000, 40),
            item("SP174", "Bánh xếp nhân rau củ đông lạnh 400g", "Thực phẩm đông lạnh", "Gói", 45000, 28),
            item("SP175", "Xúc xích Đức đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 65000, 30),
            item("SP176", "Đậu Hà Lan đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 28000, 36),
            item("SP177", "Bắp hạt ngọt đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 26000, 38),
            item("SP178", "Rau củ hỗn hợp đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 32000, 34),
            item("SP179", "Ức gà tẩm bột đông lạnh 400g", "Thực phẩm đông lạnh", "Gói", 55000, 7),
            item("SP180", "Cá hồi phi lê đông lạnh 200g", "Thực phẩm đông lạnh", "Khay", 98000, 24),

            // Rau củ: SP181–SP190.
            item("SP181", "Bắp cải trắng túi 1kg", "Rau củ", "Túi", 23000, 35),
            item("SP182", "Súp lơ xanh khay 300g", "Rau củ", "Khay", 25000, 30),
            item("SP183", "Rau muống túi 300g", "Rau củ", "Túi", 10000, 60),
            item("SP184", "Rau cải ngọt túi 300g", "Rau củ", "Túi", 11000, 56),
            item("SP185", "Bí đỏ cắt miếng khay 500g", "Rau củ", "Khay", 17000, 42),
            item("SP186", "Bí xanh túi 500g", "Rau củ", "Túi", 15000, 40),
            item("SP187", "Hành tây túi 500g", "Rau củ", "Túi", 18000, 50),
            item("SP188", "Tỏi khô túi 200g", "Rau củ", "Túi", 16000, 62),
            item("SP189", "Gừng tươi túi 200g", "Rau củ", "Túi", 12000, 45),
            item("SP190", "Xà lách lô lô túi 200g", "Rau củ", "Túi", 14000, 38),

            // Trái cây: SP191–SP200.
            item("SP191", "Lê Hàn Quốc túi 1kg", "Trái cây", "Túi", 68000, 26),
            item("SP192", "Quýt đường túi 1kg", "Trái cây", "Túi", 42000, 35),
            item("SP193", "Bưởi da xanh nguyên quả 1,2kg", "Trái cây", "Quả", 65000, 24),
            item("SP194", "Dưa hấu cắt khay 500g", "Trái cây", "Khay", 18000, 40),
            item("SP195", "Dứa gọt sẵn khay 500g", "Trái cây", "Khay", 22000, 32),
            item("SP196", "Xoài cát Hòa Lộc túi 1kg", "Trái cây", "Túi", 59000, 28),
            item("SP197", "Chôm chôm túi 500g", "Trái cây", "Túi", 24000, 30),
            item("SP198", "Sầu riêng tách múi hộp 300g", "Trái cây", "Hộp", 95000, 0),
            item("SP199", "Dâu tây Đà Lạt hộp 250g", "Trái cây", "Hộp", 49000, 22),
            item("SP200", "Kiwi xanh hộp 4 quả", "Trái cây", "Hộp", 62000, 25),

            // Gia dụng: SP201–SP210.
            item("SP201", "Bột giặt Tide hương Downy 800g", "Gia dụng", "Gói", 43000, 50),
            item("SP202", "Bột giặt Aba nhiệt sạch 800g", "Gia dụng", "Gói", 35000, 56),
            item("SP203", "Nước giặt Ariel túi 2L", "Gia dụng", "Túi", 135000, 28),
            item("SP204", "Nước tẩy quần áo Javel 1L", "Gia dụng", "Chai", 18000, 64),
            item("SP205", "Nước vệ sinh bồn cầu Vim 900ml", "Gia dụng", "Chai", 39000, 45),
            item("SP206", "Nước lau kính Gift 500ml", "Gia dụng", "Chai", 26000, 42),
            item("SP207", "Sáp thơm phòng hương lavender 180g", "Gia dụng", "Hộp", 28000, 38),
            item("SP208", "Chổi quét nhà cán dài", "Gia dụng", "Chiếc", 39000, 25),
            item("SP209", "Cây lau sàn đầu bông xoay", "Gia dụng", "Chiếc", 69000, 20),
            item("SP210", "Găng tay cao su vệ sinh cỡ M", "Gia dụng", "Đôi", 24000, 70),

            // Chăm sóc cá nhân: SP211–SP220.
            item("SP211", "Dầu gội Sunsilk mềm mượt 650g", "Chăm sóc cá nhân", "Chai", 125000, 28),
            item("SP212", "Dầu xả Dove phục hồi tóc 320g", "Chăm sóc cá nhân", "Chai", 72000, 34),
            item("SP213", "Xà bông Lifebuoy bảo vệ da 90g", "Chăm sóc cá nhân", "Bánh", 13000, 110),
            item("SP214", "Sữa rửa mặt Pond's 50g", "Chăm sóc cá nhân", "Tuýp", 45000, 46),
            item("SP215", "Kem đánh răng Colgate bạc hà 180g", "Chăm sóc cá nhân", "Tuýp", 36000, 68),
            item("SP216", "Chỉ nha khoa cuộn 50m", "Chăm sóc cá nhân", "Hộp", 29000, 42),
            item("SP217", "Dao cạo râu Gillette bộ 2 cây", "Chăm sóc cá nhân", "Vỉ", 24000, 54),
            item("SP218", "Lăn khử mùi Nivea 50ml", "Chăm sóc cá nhân", "Chai", 69000, 36),
            item("SP219", "Băng vệ sinh Diana ban ngày 8 miếng", "Chăm sóc cá nhân", "Gói", 22000, 85),
            item("SP220", "Băng vệ sinh Kotex ban đêm 4 miếng", "Chăm sóc cá nhân", "Gói", 25000, 75),

            // Mẹ & bé: SP221–SP230.
            item("SP221", "Tã dán em bé sơ sinh gói 30 miếng", "Mẹ & bé", "Gói", 85000, 38),
            item("SP222", "Tã quần em bé cỡ XL gói 30 miếng", "Mẹ & bé", "Gói", 175000, 30),
            item("SP223", "Khăn sữa cotton em bé bộ 10 chiếc", "Mẹ & bé", "Bộ", 39000, 44),
            item("SP224", "Sữa tắm gội em bé 200ml", "Mẹ & bé", "Chai", 59000, 36),
            item("SP225", "Nước rửa bình sữa em bé 500ml", "Mẹ & bé", "Chai", 52000, 34),
            item("SP226", "Bánh ăn dặm vị chuối 50g", "Mẹ & bé", "Hộp", 35000, 56),
            item("SP227", "Cháo dinh dưỡng trẻ em vị bí đỏ 240g", "Mẹ & bé", "Túi", 19000, 72),
            item("SP228", "Cốc tập uống em bé có quai 180ml", "Mẹ & bé", "Chiếc", 65000, 26),
            item("SP229", "Sữa bột Dielac Alpha Gold số 3 400g", "Mẹ & bé", "Hộp", 165000, 22),
            item("SP230", "Bàn chải đánh răng trẻ em lông mềm", "Mẹ & bé", "Chiếc", 19000, 5),

            // Văn phòng phẩm: SP231–SP240.
            item("SP231", "Bút bi Thiên Long mực đỏ", "Văn phòng phẩm", "Cây", 5000, 160),
            item("SP232", "Bút bi Thiên Long mực đen", "Văn phòng phẩm", "Cây", 5000, 160),
            item("SP233", "Bút dạ quang màu vàng", "Văn phòng phẩm", "Cây", 9000, 100),
            item("SP234", "Vở học sinh 200 trang kẻ ngang", "Văn phòng phẩm", "Cuốn", 17000, 100),
            item("SP235", "Sổ tay bìa cứng khổ A6 120 trang", "Văn phòng phẩm", "Cuốn", 22000, 62),
            item("SP236", "Băng keo trong khổ 48mm dài 50m", "Văn phòng phẩm", "Cuộn", 12000, 80),
            item("SP237", "Kéo học sinh đầu tròn 13cm", "Văn phòng phẩm", "Chiếc", 14000, 55),
            item("SP238", "Hồ dán khô học sinh 8g", "Văn phòng phẩm", "Thỏi", 7000, 90),
            item("SP239", "Bìa hồ sơ nhựa khổ A4", "Văn phòng phẩm", "Chiếc", 6000, 110),
            item("SP240", "Giấy in A4 định lượng 70gsm 100 tờ", "Văn phòng phẩm", "Xấp", 18000, 70),

            // Đồ dùng nhà bếp: SP241–SP250.
            item("SP241", "Ly thủy tinh uống nước 300ml", "Đồ dùng nhà bếp", "Chiếc", 19000, 65),
            item("SP242", "Cốc sứ có quai 350ml", "Đồ dùng nhà bếp", "Chiếc", 29000, 42),
            item("SP243", "Bát sứ trắng đường kính 12cm", "Đồ dùng nhà bếp", "Chiếc", 18000, 70),
            item("SP244", "Đĩa sứ trắng đường kính 20cm", "Đồ dùng nhà bếp", "Chiếc", 25000, 50),
            item("SP245", "Thìa inox bộ 6 chiếc", "Đồ dùng nhà bếp", "Bộ", 32000, 38),
            item("SP246", "Đũa gỗ gia đình bộ 5 đôi", "Đồ dùng nhà bếp", "Bộ", 22000, 44),
            item("SP247", "Rổ nhựa đựng rau đường kính 25cm", "Đồ dùng nhà bếp", "Chiếc", 18000, 46),
            item("SP248", "Thớt nhựa chữ nhật 20 × 30cm", "Đồ dùng nhà bếp", "Chiếc", 39000, 28),
            item("SP249", "Dao gọt trái cây lưỡi inox 10cm", "Đồ dùng nhà bếp", "Chiếc", 25000, 36),
            item("SP250", "Kẹp gắp thực phẩm inox 23cm", "Đồ dùng nhà bếp", "Chiếc", 28000, 32),

            // Thực phẩm ăn liền: SP251–SP260.
            item("SP251", "Mì Omachi sườn hầm ngũ quả 80g", "Thực phẩm ăn liền", "Gói", 9000, 170),
            item("SP252", "Mì Kokomi tôm chua cay 65g", "Thực phẩm ăn liền", "Gói", 4000, 200),
            item("SP253", "Mì 3 Miền bò hầm 65g", "Thực phẩm ăn liền", "Gói", 4500, 180),
            item("SP254", "Mì trộn Hảo Hảo vị tôm xào 75g", "Thực phẩm ăn liền", "Gói", 6000, 160),
            item("SP255", "Miến Phú Hương sườn heo 58g", "Thực phẩm ăn liền", "Gói", 11000, 110),
            item("SP256", "Bún riêu cua Vifon ăn liền 70g", "Thực phẩm ăn liền", "Gói", 8500, 100),
            item("SP257", "Hủ tiếu Nam Vang ăn liền 65g", "Thực phẩm ăn liền", "Gói", 8000, 105),
            item("SP258", "Cháo nấm ăn liền gói 50g", "Thực phẩm ăn liền", "Gói", 6000, 120),
            item("SP259", "Phở gà Vifon ăn liền 65g", "Thực phẩm ăn liền", "Gói", 8000, 115),
            item("SP260", "Súp cua ăn liền ly 50g", "Thực phẩm ăn liền", "Ly", 18000, 60),

            // Đồ hộp: SP261–SP270.
            item("SP261", "Cá ngừ ngâm dầu hộp 185g", "Đồ hộp", "Hộp", 32000, 68),
            item("SP262", "Cá nục sốt cà hộp 155g", "Đồ hộp", "Hộp", 18000, 90),
            item("SP263", "Thịt heo hầm đóng hộp 170g", "Đồ hộp", "Hộp", 35000, 52),
            item("SP264", "Thịt gà xé đóng hộp 150g", "Đồ hộp", "Hộp", 39000, 38),
            item("SP265", "Bắp ngọt đóng hộp 400g", "Đồ hộp", "Hộp", 25000, 62),
            item("SP266", "Đậu đỏ đóng hộp 400g", "Đồ hộp", "Hộp", 23000, 48),
            item("SP267", "Nấm mỡ đóng hộp 400g", "Đồ hộp", "Hộp", 32000, 42),
            item("SP268", "Dứa khoanh ngâm nước đường hộp 565g", "Đồ hộp", "Hộp", 29000, 36),
            item("SP269", "Đào ngâm nước đường hộp 825g", "Đồ hộp", "Hộp", 59000, 24),
            item("SP270", "Ô liu xanh ngâm hũ 340g", "Đồ hộp", "Hũ", 65000, 0),

            // Hạt & ngũ cốc: SP271–SP280.
            item("SP271", "Hạt điều rang muối hộp 150g", "Hạt & ngũ cốc", "Hộp", 49000, 42),
            item("SP272", "Hạnh nhân rang nguyên vị túi 150g", "Hạt & ngũ cốc", "Túi", 59000, 32),
            item("SP273", "Hạt óc chó tách vỏ túi 150g", "Hạt & ngũ cốc", "Túi", 65000, 28),
            item("SP274", "Hạt hướng dương vị dừa 150g", "Hạt & ngũ cốc", "Gói", 18000, 85),
            item("SP275", "Đậu phộng rang tỏi ớt 200g", "Hạt & ngũ cốc", "Hũ", 24000, 60),
            item("SP276", "Ngũ cốc dinh dưỡng Nesvita hộp 10 gói", "Hạt & ngũ cốc", "Hộp", 52000, 40),
            item("SP277", "Ngũ cốc ăn sáng vị sô cô la 170g", "Hạt & ngũ cốc", "Hộp", 45000, 36),
            item("SP278", "Mè đen nguyên hạt túi 200g", "Hạt & ngũ cốc", "Túi", 22000, 46),
            item("SP279", "Hạt quinoa trắng túi 300g", "Hạt & ngũ cốc", "Túi", 78000, 0),
            item("SP280", "Hạt chia túi 200g", "Hạt & ngũ cốc", "Túi", 49000, 10),

            // Chăm sóc thú cưng: SP281–SP290.
            item("SP281", "Thức ăn hạt cho mèo vị cá biển 400g", "Chăm sóc thú cưng", "Túi", 42000, 52),
            item("SP282", "Thức ăn hạt cho chó trưởng thành 1kg", "Chăm sóc thú cưng", "Túi", 75000, 36),
            item("SP283", "Pate cho mèo vị cá ngừ gói 85g", "Chăm sóc thú cưng", "Gói", 13000, 100),
            item("SP284", "Pate cho chó vị bò gói 100g", "Chăm sóc thú cưng", "Gói", 15000, 85),
            item("SP285", "Bánh thưởng cho chó vị sữa 100g", "Chăm sóc thú cưng", "Gói", 24000, 58),
            item("SP286", "Thanh thưởng cho mèo vị gà bộ 4 thanh", "Chăm sóc thú cưng", "Gói", 22000, 62),
            item("SP287", "Cát vệ sinh cho mèo hương trà xanh 5L", "Chăm sóc thú cưng", "Túi", 58000, 24),
            item("SP288", "Dầu tắm thú cưng hương nhẹ 250ml", "Chăm sóc thú cưng", "Chai", 45000, 30),
            item("SP289", "Túi nhặt chất thải thú cưng bộ 3 cuộn", "Chăm sóc thú cưng", "Bộ", 18000, 45),
            item("SP290", "Bát nhựa đựng thức ăn thú cưng 500ml", "Chăm sóc thú cưng", "Chiếc", 19000, 38),

            // Bánh mì & bánh ngọt: SP291–SP300.
            item("SP291", "Bánh mì sandwich lát gói 250g", "Bánh mì & bánh ngọt", "Gói", 22000, 45),
            item("SP292", "Bánh mì hoa cúc gói 200g", "Bánh mì & bánh ngọt", "Gói", 32000, 34),
            item("SP293", "Bánh sừng bò bơ gói 2 chiếc", "Bánh mì & bánh ngọt", "Gói", 25000, 38),
            item("SP294", "Bánh mì nhân đậu đỏ gói 100g", "Bánh mì & bánh ngọt", "Gói", 12000, 60),
            item("SP295", "Bánh bông lan cuộn kem vani 120g", "Bánh mì & bánh ngọt", "Gói", 16000, 52),
            item("SP296", "Bánh muffin sô cô la hộp 2 chiếc", "Bánh mì & bánh ngọt", "Hộp", 29000, 32),
            item("SP297", "Bánh chuối nướng cắt lát 150g", "Bánh mì & bánh ngọt", "Gói", 18000, 40),
            item("SP298", "Bánh su kem hộp 6 chiếc", "Bánh mì & bánh ngọt", "Hộp", 32000, 28),
            item("SP299", "Bánh macaron nhiều vị hộp 6 chiếc", "Bánh mì & bánh ngọt", "Hộp", 65000, 0),
            item("SP300", "Bánh donut phủ sô cô la hộp 2 chiếc", "Bánh mì & bánh ngọt", "Hộp", 28000, 36),

            // Sữa & đồ uống: SP301–SP310.
            item("SP301", "Sữa tươi Vinamilk vị dâu 180ml", "Sữa & đồ uống", "Hộp", 8000, 150),
            item("SP302", "Sữa Dutch Lady vị sô cô la 180ml", "Sữa & đồ uống", "Hộp", 8500, 125),
            item("SP303", "Sữa tươi TH true MILK ít đường 1L", "Sữa & đồ uống", "Hộp", 36000, 70),
            item("SP304", "Sữa tươi Mộc Châu có đường 180ml", "Sữa & đồ uống", "Hộp", 7500, 140),
            item("SP305", "Sữa dinh dưỡng NuVita vị vani 180ml", "Sữa & đồ uống", "Hộp", 7000, 120),
            item("SP306", "Sữa trái cây Nutriboost vị cam 297ml", "Sữa & đồ uống", "Chai", 13000, 85),
            item("SP307", "Sữa đậu nành Fami Canxi 200ml", "Sữa & đồ uống", "Hộp", 7500, 135),
            item("SP308", "Sữa hạt hạnh nhân ít đường 180ml", "Sữa & đồ uống", "Hộp", 14000, 60),
            item("SP309", "Sữa yến mạch nguyên bản 1L", "Sữa & đồ uống", "Hộp", 49000, 36),
            item("SP310", "Sữa tươi thanh trùng Đà Lạt Milk 450ml", "Sữa & đồ uống", "Chai", 25000, 40),

            // Nước giải khát: SP311–SP320.
            item("SP311", "Pepsi nguyên bản chai 1,5L", "Nước giải khát", "Chai", 21000, 100),
            item("SP312", "Pepsi không đường lon 320ml", "Nước giải khát", "Lon", 11000, 130),
            item("SP313", "Sprite hương chanh 320ml", "Nước giải khát", "Lon", 10000, 145),
            item("SP314", "Fanta vị cam chai 1,5L", "Nước giải khát", "Chai", 20000, 90),
            item("SP315", "Nước tăng lực Sting vàng 330ml", "Nước giải khát", "Lon", 11000, 110),
            item("SP316", "Nước tăng lực Warrior vị nho 325ml", "Nước giải khát", "Lon", 12000, 95),
            item("SP317", "Nước uống Pocari Sweat 500ml", "Nước giải khát", "Chai", 16000, 75),
            item("SP318", "Nước cam Twister 455ml", "Nước giải khát", "Chai", 12000, 85),
            item("SP319", "Nước trái vải lon 320ml", "Nước giải khát", "Lon", 15000, 55),
            item("SP320", "Soda Schweppes nguyên bản 330ml", "Nước giải khát", "Lon", 12000, 7),

            // Trà & cà phê: SP321–SP330.
            item("SP321", "Cà phê rang xay Trung Nguyên Sáng Tạo 2 340g", "Trà & cà phê", "Gói", 85000, 30),
            item("SP322", "Cà phê Nescafé đen đá hộp 15 gói", "Trà & cà phê", "Hộp", 45000, 48),
            item("SP323", "Cà phê Wake-Up hương chồn hộp 18 gói", "Trà & cà phê", "Hộp", 39000, 50),
            item("SP324", "Trà atisô Đà Lạt hộp 20 túi lọc", "Trà & cà phê", "Hộp", 38000, 42),
            item("SP325", "Trà sen truyền thống túi 100g", "Trà & cà phê", "Túi", 45000, 35),
            item("SP326", "Trà ô long nguyên lá túi 100g", "Trà & cà phê", "Túi", 59000, 28),
            item("SP327", "Trà hoa đậu biếc khô túi 30g", "Trà & cà phê", "Túi", 35000, 32),
            item("SP328", "Trà tắc hòa tan Nestea hộp 16 gói", "Trà & cà phê", "Hộp", 38000, 55),
            item("SP329", "Bột trà xanh matcha túi 100g", "Trà & cà phê", "Túi", 65000, 26),
            item("SP330", "Cà phê hạt rang mộc Robusta 200g", "Trà & cà phê", "Túi", 55000, 36),

            // Bánh kẹo: SP331–SP340.
            item("SP331", "Bánh Custas kem trứng hộp 235g", "Bánh kẹo", "Hộp", 49000, 48),
            item("SP332", "Bánh Solite bơ sữa hộp 216g", "Bánh kẹo", "Hộp", 39000, 55),
            item("SP333", "Bánh quy mè giòn gói 135g", "Bánh kẹo", "Gói", 18000, 72),
            item("SP334", "Bánh xốp Loacker vị vani 110g", "Bánh kẹo", "Gói", 39000, 34),
            item("SP335", "Sô cô la Snickers thanh 51g", "Bánh kẹo", "Thanh", 22000, 70),
            item("SP336", "Kẹo mềm Chew Chew vị trái cây 100g", "Bánh kẹo", "Gói", 17000, 88),
            item("SP337", "Thạch rau câu trái cây túi 180g", "Bánh kẹo", "Túi", 19000, 80),
            item("SP338", "Snack Oishi vị tôm cay 45g", "Bánh kẹo", "Gói", 7000, 150),
            item("SP339", "Snack Poca vị phô mai 30g", "Bánh kẹo", "Gói", 6000, 160),
            item("SP340", "Bánh que nhân sô cô la gói 60g", "Bánh kẹo", "Gói", 15000, 65),

            // Thực phẩm khô: SP341–SP350.
            item("SP341", "Mì gạo lứt sợi nhỏ gói 250g", "Thực phẩm khô", "Gói", 27000, 40),
            item("SP342", "Phở gạo lứt khô gói 200g", "Thực phẩm khô", "Gói", 25000, 44),
            item("SP343", "Bánh đa đỏ Hải Phòng gói 300g", "Thực phẩm khô", "Gói", 24000, 55),
            item("SP344", "Bột bánh xèo Hương Xưa 400g", "Thực phẩm khô", "Gói", 19000, 62),
            item("SP345", "Bột bánh cuốn Tài Ký 400g", "Thực phẩm khô", "Gói", 21000, 58),
            item("SP346", "Đậu nành hạt khô túi 500g", "Thực phẩm khô", "Túi", 24000, 46),
            item("SP347", "Đậu đen xanh lòng túi 500g", "Thực phẩm khô", "Túi", 29000, 42),
            item("SP348", "Tép khô túi 100g", "Thực phẩm khô", "Túi", 42000, 28),
            item("SP349", "Gạo ST24 túi 5kg", "Thực phẩm khô", "Túi", 155000, 24),
            item("SP350", "Bột nếp thơm túi 500g", "Thực phẩm khô", "Túi", 23000, 48),

            // Gia vị: SP351–SP360.
            item("SP351", "Nước mắm Chinsu cá cơm 500ml", "Gia vị", "Chai", 39000, 58),
            item("SP352", "Nước tương Lee Kum Kee 500ml", "Gia vị", "Chai", 42000, 36),
            item("SP353", "Dầu hào Maggi chai 350g", "Gia vị", "Chai", 32000, 48),
            item("SP354", "Bột cà ri gói 50g", "Gia vị", "Gói", 12000, 65),
            item("SP355", "Bột ngũ vị hương gói 25g", "Gia vị", "Gói", 8000, 80),
            item("SP356", "Ớt bột nguyên chất hũ 100g", "Gia vị", "Hũ", 24000, 42),
            item("SP357", "Mật ong hoa nhãn chai 500ml", "Gia vị", "Chai", 95000, 30),
            item("SP358", "Muối tiêu chanh hũ 60g", "Gia vị", "Hũ", 13000, 72),
            item("SP359", "Hạt nêm rau củ gói 180g", "Gia vị", "Gói", 19000, 56),
            item("SP360", "Dầu ô liu nguyên chất chai 250ml", "Gia vị", "Chai", 98000, 5),

            // Thực phẩm tươi: SP361–SP370.
            item("SP361", "Thịt bò xay khay 250g", "Thực phẩm tươi", "Khay", 62000, 24),
            item("SP362", "Thịt heo xay khay 500g", "Thực phẩm tươi", "Khay", 58000, 28),
            item("SP363", "Cánh gà tươi khay 500g", "Thực phẩm tươi", "Khay", 52000, 26),
            item("SP364", "Trứng cút hộp 30 quả", "Thực phẩm tươi", "Hộp", 25000, 45),
            item("SP365", "Đậu hũ ky tươi gói 200g", "Thực phẩm tươi", "Gói", 22000, 32),
            item("SP366", "Chả cá chiên tươi gói 300g", "Thực phẩm tươi", "Gói", 39000, 30),
            item("SP367", "Giò sống khay 250g", "Thực phẩm tươi", "Khay", 35000, 28),
            item("SP368", "Lạp xưởng tươi gói 250g", "Thực phẩm tươi", "Gói", 48000, 0),
            item("SP369", "Phô mai Con Bò Cười hộp 8 miếng 120g", "Thực phẩm tươi", "Hộp", 39000, 46),
            item("SP370", "Phô mai kem nguyên bản hộp 200g", "Thực phẩm tươi", "Hộp", 65000, 25),

            // Thực phẩm đông lạnh: SP371–SP380.
            item("SP371", "Ba chỉ bò Mỹ đông lạnh khay 300g", "Thực phẩm đông lạnh", "Khay", 79000, 28),
            item("SP372", "Cá trứng đông lạnh gói 250g", "Thực phẩm đông lạnh", "Gói", 48000, 32),
            item("SP373", "Mực khoanh đông lạnh gói 300g", "Thực phẩm đông lạnh", "Gói", 59000, 26),
            item("SP374", "Tôm nõn đông lạnh gói 300g", "Thực phẩm đông lạnh", "Gói", 69000, 24),
            item("SP375", "Sủi cảo nhân tôm đông lạnh 400g", "Thực phẩm đông lạnh", "Gói", 65000, 30),
            item("SP376", "Bánh gạo Hàn Quốc đông lạnh 500g", "Thực phẩm đông lạnh", "Gói", 39000, 36),
            item("SP377", "Nấm đùi gà đông lạnh gói 500g", "Thực phẩm đông lạnh", "Gói", 45000, 28),
            item("SP378", "Bánh pizza mini đông lạnh 200g", "Thực phẩm đông lạnh", "Hộp", 45000, 34),
            item("SP379", "Kem Wall's sô cô la que 55g", "Thực phẩm đông lạnh", "Que", 12000, 8),
            item("SP380", "Cá basa phi lê đông lạnh gói 500g", "Thực phẩm đông lạnh", "Gói", 42000, 32),

            // Rau củ: SP381–SP390.
            item("SP381", "Bắp non khay 200g", "Rau củ", "Khay", 18000, 36),
            item("SP382", "Ớt chuông xanh túi 300g", "Rau củ", "Túi", 24000, 30),
            item("SP383", "Ớt chuông đỏ túi 300g", "Rau củ", "Túi", 29000, 28),
            item("SP384", "Củ dền túi 500g", "Rau củ", "Túi", 19000, 40),
            item("SP385", "Cần tây túi 200g", "Rau củ", "Túi", 14000, 38),
            item("SP386", "Hành lá gói 100g", "Rau củ", "Gói", 8000, 60),
            item("SP387", "Rau ngò rí gói 100g", "Rau củ", "Gói", 7000, 55),
            item("SP388", "Giá đỗ sạch túi 300g", "Rau củ", "Túi", 9000, 65),
            item("SP389", "Cà tím túi 500g", "Rau củ", "Túi", 16000, 42),
            item("SP390", "Su su túi 500g", "Rau củ", "Túi", 13000, 46),

            // Trái cây: SP391–SP400.
            item("SP391", "Nhãn lồng túi 500g", "Trái cây", "Túi", 29000, 30),
            item("SP392", "Vải thiều túi 1kg", "Trái cây", "Túi", 49000, 26),
            item("SP393", "Măng cụt túi 500g", "Trái cây", "Túi", 45000, 24),
            item("SP394", "Mít tách múi hộp 300g", "Trái cây", "Hộp", 29000, 32),
            item("SP395", "Đu đủ chín túi 1kg", "Trái cây", "Túi", 24000, 36),
            item("SP396", "Chuối cau túi 500g", "Trái cây", "Túi", 19000, 42),
            item("SP397", "Bơ 034 túi 1kg", "Trái cây", "Túi", 48000, 28),
            item("SP398", "Dưa lưới vàng cắt khay 500g", "Trái cây", "Khay", 32000, 0),
            item("SP399", "Cherry đỏ hộp 250g", "Trái cây", "Hộp", 89000, 22),
            item("SP400", "Mận An Phước túi 500g", "Trái cây", "Túi", 24000, 35),

            // Gia dụng: SP401–SP410.
            item("SP401", "Nước rửa chén Mỹ Hảo chai 800g", "Gia dụng", "Chai", 22000, 64),
            item("SP402", "Nước rửa chén Sunlight chanh can 3,6kg", "Gia dụng", "Can", 95000, 32),
            item("SP403", "Bột giặt Lix hương hoa gói 3kg", "Gia dụng", "Gói", 89000, 35),
            item("SP404", "Nước giặt Surf túi 2,4L", "Gia dụng", "Túi", 105000, 28),
            item("SP405", "Nước xả vải Downy hương nắng mai 1,5L", "Gia dụng", "Túi", 85000, 36),
            item("SP406", "Túi hút ẩm tủ quần áo bộ 10 túi", "Gia dụng", "Bộ", 24000, 48),
            item("SP407", "Khăn lau nhà sợi nhỏ bộ 3 chiếc", "Gia dụng", "Bộ", 28000, 45),
            item("SP408", "Bàn chải chà sàn cán nhựa", "Gia dụng", "Chiếc", 19000, 52),
            item("SP409", "Kẹp phơi quần áo bộ 20 chiếc", "Gia dụng", "Bộ", 22000, 58),
            item("SP410", "Móc treo quần áo nhựa bộ 10 chiếc", "Gia dụng", "Bộ", 25000, 50),

            // Chăm sóc cá nhân: SP411–SP420.
            item("SP411", "Dầu gội Pantene suôn mượt 340g", "Chăm sóc cá nhân", "Chai", 79000, 34),
            item("SP412", "Dầu gội Head & Shoulders bạc hà 380ml", "Chăm sóc cá nhân", "Chai", 89000, 32),
            item("SP413", "Sữa dưỡng thể Vaseline chai 200ml", "Chăm sóc cá nhân", "Chai", 85000, 30),
            item("SP414", "Sữa tắm Dove dưỡng ẩm chai 500g", "Chăm sóc cá nhân", "Chai", 95000, 28),
            item("SP415", "Kem dưỡng da Nivea hộp 50ml", "Chăm sóc cá nhân", "Hộp", 59000, 36),
            item("SP416", "Sữa rửa mặt Cetaphil chai 125ml", "Chăm sóc cá nhân", "Chai", 129000, 24),
            item("SP417", "Khăn mặt cotton 30 × 50cm", "Chăm sóc cá nhân", "Chiếc", 24000, 68),
            item("SP418", "Khăn tắm cotton 60 × 120cm", "Chăm sóc cá nhân", "Chiếc", 65000, 38),
            item("SP419", "Bọt cạo râu Gillette chai 175g", "Chăm sóc cá nhân", "Chai", 69000, 26),
            item("SP420", "Bông tắm lưới có dây treo", "Chăm sóc cá nhân", "Chiếc", 15000, 85),

            // Mẹ & bé: SP421–SP430.
            item("SP421", "Tã dán em bé cỡ S gói 56 miếng", "Mẹ & bé", "Gói", 189000, 26),
            item("SP422", "Tã dán em bé cỡ L gói 44 miếng", "Mẹ & bé", "Gói", 195000, 24),
            item("SP423", "Khăn ướt Mamamy không mùi 80 tờ", "Mẹ & bé", "Gói", 28000, 82),
            item("SP424", "Áo liền thân sơ sinh cotton cỡ 3 tháng", "Mẹ & bé", "Chiếc", 65000, 32),
            item("SP425", "Núm ti bình sữa silicone bộ 2 chiếc", "Mẹ & bé", "Bộ", 35000, 36),
            item("SP426", "Thìa ăn dặm silicone cán mềm", "Mẹ & bé", "Chiếc", 29000, 44),
            item("SP427", "Bát ăn dặm có đế hút 250ml", "Mẹ & bé", "Chiếc", 50000, 30),
            item("SP428", "Vòng gặm nướu em bé hình trái cây", "Mẹ & bé", "Chiếc", 49000, 28),
            item("SP429", "Bột ăn dặm vị gạo táo hộp 200g", "Mẹ & bé", "Hộp", 58000, 34),
            item("SP430", "Tã bơi em bé gói 3 miếng", "Mẹ & bé", "Gói", 35000, 6),

            // Văn phòng phẩm: SP431–SP440.
            item("SP431", "Bút gel mực xanh ngòi 0,5mm", "Văn phòng phẩm", "Cây", 12000, 110),
            item("SP432", "Kẹp giấy kim loại hộp 50 chiếc", "Văn phòng phẩm", "Hộp", 8000, 80),
            item("SP433", "Kim bấm số 10 hộp 1.000 kim", "Văn phòng phẩm", "Hộp", 6000, 95),
            item("SP434", "Dụng cụ bấm kim mini", "Văn phòng phẩm", "Chiếc", 25000, 42),
            item("SP435", "Kẹp bướm hồ sơ 19mm hộp 12 chiếc", "Văn phòng phẩm", "Hộp", 15000, 60),
            item("SP436", "Bút chì màu hộp 12 cây", "Văn phòng phẩm", "Hộp", 28000, 65),
            item("SP437", "Tập vẽ khổ A4 20 tờ", "Văn phòng phẩm", "Tập", 15000, 75),
            item("SP438", "Giấy màu thủ công khổ A4 10 tờ", "Văn phòng phẩm", "Tập", 10000, 80),
            item("SP439", "Bộ thước học sinh 4 món", "Văn phòng phẩm", "Bộ", 18000, 55),
            item("SP440", "Phong bì trắng gói 10 chiếc", "Văn phòng phẩm", "Gói", 8000, 90),

            // Đồ dùng nhà bếp: SP441–SP450.
            item("SP441", "Dụng cụ gọt rau củ lưỡi inox", "Đồ dùng nhà bếp", "Chiếc", 12000, 60),
            item("SP442", "Muôi múc canh inox 28cm", "Đồ dùng nhà bếp", "Chiếc", 25000, 45),
            item("SP443", "Xẻng đảo thức ăn bằng gỗ 30cm", "Đồ dùng nhà bếp", "Chiếc", 17000, 48),
            item("SP444", "Phễu nhựa rót nước đường kính 10cm", "Đồ dùng nhà bếp", "Chiếc", 9000, 65),
            item("SP445", "Tô inox trộn thực phẩm đường kính 20cm", "Đồ dùng nhà bếp", "Chiếc", 35000, 34),
            item("SP446", "Khăn lau bếp sợi tre bộ 3 chiếc", "Đồ dùng nhà bếp", "Bộ", 25000, 46),
            item("SP447", "Giấy nến nướng bánh cuộn 5m", "Đồ dùng nhà bếp", "Cuộn", 25000, 40),
            item("SP448", "Khay làm đá nhựa 14 ngăn", "Đồ dùng nhà bếp", "Chiếc", 15000, 56),
            item("SP449", "Bình nước nhựa có nắp 1L", "Đồ dùng nhà bếp", "Chiếc", 39000, 32),
            item("SP450", "Hộp bảo quản thực phẩm chữ nhật 1,5L", "Đồ dùng nhà bếp", "Hộp", 45000, 30),

            // Thực phẩm ăn liền: SP451–SP460.
            item("SP451", "Mì Mama lẩu Thái gói 80g", "Thực phẩm ăn liền", "Gói", 12000, 100),
            item("SP452", "Mì Cung Đình bò hầm gói 80g", "Thực phẩm ăn liền", "Gói", 11000, 110),
            item("SP453", "Mì udon sốt tương gói 200g", "Thực phẩm ăn liền", "Gói", 29000, 48),
            item("SP454", "Mì ramen Hàn Quốc ly 65g", "Thực phẩm ăn liền", "Ly", 19000, 72),
            item("SP455", "Cơm trộn rau củ ăn liền hộp 150g", "Thực phẩm ăn liền", "Hộp", 25000, 44),
            item("SP456", "Xôi gà ăn liền hộp 180g", "Thực phẩm ăn liền", "Hộp", 23000, 40),
            item("SP457", "Cháo tươi cá hồi túi 240g", "Thực phẩm ăn liền", "Túi", 22000, 55),
            item("SP458", "Rong biển sấy ăn liền gói 4g", "Thực phẩm ăn liền", "Gói", 8000, 130),
            item("SP459", "Súp ngô ăn liền gói 40g", "Thực phẩm ăn liền", "Gói", 9000, 90),
            item("SP460", "Miến trộn kim chi gói 60g", "Thực phẩm ăn liền", "Gói", 18000, 64),

            // Đồ hộp: SP461–SP470.
            item("SP461", "Cá trích sốt cà hộp 155g", "Đồ hộp", "Hộp", 22000, 72),
            item("SP462", "Bò hầm rau củ hộp 200g", "Đồ hộp", "Hộp", 55000, 36),
            item("SP463", "Pate gan vị cay hộp 100g", "Đồ hộp", "Hộp", 19000, 58),
            item("SP464", "Măng lát đóng hộp 500g", "Đồ hộp", "Hộp", 28000, 42),
            item("SP465", "Đậu gà đóng hộp 400g", "Đồ hộp", "Hộp", 29000, 40),
            item("SP466", "Đậu Hà Lan đóng hộp 400g", "Đồ hộp", "Hộp", 24000, 44),
            item("SP467", "Nước cốt dừa đóng hộp 400ml", "Đồ hộp", "Hộp", 32000, 50),
            item("SP468", "Nước cốt dừa đóng hộp 200ml", "Đồ hộp", "Hộp", 22000, 62),
            item("SP469", "Vải ngâm nước đường hộp 565g", "Đồ hộp", "Hộp", 39000, 30),
            item("SP470", "Dưa chuột ngâm giấm hũ 350g", "Đồ hộp", "Hũ", 28000, 0),

            // Hạt & ngũ cốc: SP471–SP480.
            item("SP471", "Granola trái cây sấy túi 300g", "Hạt & ngũ cốc", "Túi", 69000, 35),
            item("SP472", "Granola vị sô cô la túi 300g", "Hạt & ngũ cốc", "Túi", 72000, 32),
            item("SP473", "Mè trắng nguyên hạt túi 200g", "Hạt & ngũ cốc", "Túi", 18000, 55),
            item("SP474", "Đậu Hà Lan rang tỏi túi 150g", "Hạt & ngũ cốc", "Túi", 22000, 60),
            item("SP475", "Hạt bí rang nguyên vị túi 150g", "Hạt & ngũ cốc", "Túi", 35000, 45),
            item("SP476", "Hạt macca tách vỏ hộp 150g", "Hạt & ngũ cốc", "Hộp", 89000, 24),
            item("SP477", "Hạt dẻ cười rang muối túi 150g", "Hạt & ngũ cốc", "Túi", 79000, 26),
            item("SP478", "Nho khô vàng túi 200g", "Hạt & ngũ cốc", "Túi", 39000, 42),
            item("SP479", "Nam việt quất sấy túi 150g", "Hạt & ngũ cốc", "Túi", 49000, 0),
            item("SP480", "Ngũ cốc yến mạch trộn hạt túi 250g", "Hạt & ngũ cốc", "Túi", 59000, 10),

            // Chăm sóc thú cưng: SP481–SP490.
            item("SP481", "Thức ăn hạt cho mèo con vị cá ngừ 400g", "Chăm sóc thú cưng", "Túi", 45000, 48),
            item("SP482", "Thức ăn hạt cho mèo vị cá hồi 1,2kg", "Chăm sóc thú cưng", "Túi", 115000, 28),
            item("SP483", "Thức ăn hạt cho chó con 400g", "Chăm sóc thú cưng", "Túi", 38000, 40),
            item("SP484", "Thức ăn ướt cho chó vị bò hộp 375g", "Chăm sóc thú cưng", "Hộp", 32000, 38),
            item("SP485", "Pate cho mèo vị gà cá hồi gói 85g", "Chăm sóc thú cưng", "Gói", 14000, 90),
            item("SP486", "Thưởng dạng lỏng cho mèo vị cá bộ 4 thanh", "Chăm sóc thú cưng", "Gói", 25000, 65),
            item("SP487", "Bánh thưởng làm sạch răng cho chó 75g", "Chăm sóc thú cưng", "Gói", 22000, 54),
            item("SP488", "Cát đậu nành vệ sinh cho mèo túi 6L", "Chăm sóc thú cưng", "Túi", 89000, 24),
            item("SP489", "Cát vệ sinh cho mèo gói 1L", "Chăm sóc thú cưng", "Gói", 22000, 45),
            item("SP490", "Dây dắt thú cưng dài 1,2m", "Chăm sóc thú cưng", "Chiếc", 39000, 32),

            // Bánh mì & bánh ngọt: SP491–SP500.
            item("SP491", "Bánh mì baguette gói 2 ổ", "Bánh mì & bánh ngọt", "Gói", 25000, 45),
            item("SP492", "Bánh mì gối nguyên cám gói 250g", "Bánh mì & bánh ngọt", "Gói", 29000, 38),
            item("SP493", "Bánh mì nhân phô mai gói 2 chiếc", "Bánh mì & bánh ngọt", "Gói", 22000, 50),
            item("SP494", "Bánh mì chà bông trứng muối 150g", "Bánh mì & bánh ngọt", "Gói", 19000, 52),
            item("SP495", "Bánh crepe sầu riêng hộp 2 chiếc", "Bánh mì & bánh ngọt", "Hộp", 39000, 28),
            item("SP496", "Bánh tiramisu ly 90g", "Bánh mì & bánh ngọt", "Ly", 29000, 26),
            item("SP497", "Bánh brownie ca cao gói 100g", "Bánh mì & bánh ngọt", "Gói", 25000, 34),
            item("SP498", "Bánh cheesecake hộp 90g", "Bánh mì & bánh ngọt", "Hộp", 32000, 30),
            item("SP499", "Bánh bông lan trứng muối hộp 150g", "Bánh mì & bánh ngọt", "Hộp", 28000, 0),
            item("SP500", "Bánh cuộn kem sô cô la gói 120g", "Bánh mì & bánh ngọt", "Gói", 18000, 48)
    );

    /** Immutable, stable-ID sample rows that can be imported repeatedly without replacing existing products. */
    public static List<Product> additional() { return ADDITIONAL; }

    private static Product item(String id, String name, String category, String unit, long price, int stock) {
        return new Product(id, name, category, unit, price, stock, true);
    }
}
