# Thiết kế frontend — Ride-Hailing & Logistics

Tài liệu thiết kế cho ứng dụng web React phục vụ ba nhóm người dùng: **khách hàng**, **tài xế** và
**nhân viên / quản trị**. Mã nguồn nằm ở `frontend/`; tài liệu này chốt màn hình, luồng, cấu trúc thư mục
và thư viện. Giao diện theo prototype "RHL Khách hàng" (nhận diện đường phố Sài Gòn, xem [mục 9](#9-hệ-thống-giao-diện)).

Mọi endpoint nêu ở đây đều đã có trong backend hiện tại (gọi qua api-gateway `:8080`, WebSocket gọi thẳng
realtime-gateway `:8085/ws`). Những chỗ backend chưa có được gom ở [mục 10](#10-khoảng-trống-phía-backend).

## 1. Phạm vi

| Nhóm | Thiết bị chính | Việc phải làm được |
|---|---|---|
| Khách hàng | Điện thoại | Đăng ký, lấy báo giá, đặt chuyến / giao hàng, theo dõi tài xế, huỷ, xem thanh toán và lịch sử |
| Tài xế | Điện thoại | Hoàn thiện hồ sơ, bật online, nhận / từ chối offer, chạy chuyến |
| Quản trị viên | Máy tính | Duyệt hồ sơ, tra cứu chuyến, thanh toán / hoàn tiền, bảng giá và phân quyền |

Ngoài phạm vi, theo README §2: đặt lịch trước, nhiều điểm dừng, coupon, chat, đa ngôn ngữ, ví tài xế (nhà cung cấp thanh toán mô phỏng giữ ví).
Giao diện chỉ có tiếng Việt, tiền VND, giờ hiển thị theo múi giờ máy người dùng (server trả UTC).

## 2. Công nghệ

Chọn bản ổn định mới nhất của từng thư viện tại thời điểm khởi tạo dự án, và kiểm tra vòng đời hỗ trợ
trước khi chốt.

| Hạng mục | Lựa chọn | Lý do |
|---|---|---|
| Ngôn ngữ | TypeScript (strict) | Hợp đồng API nhiều trường; bắt lỗi kiểu ngay lúc viết |
| Build | Vite | Khởi động nhanh, cấu hình ít; không cần SSR vì mọi trang đều sau đăng nhập |
| UI | React | Theo yêu cầu |
| Điều hướng | React Router | Route lồng nhau theo vai trò, lazy-load từng khu vực |
| Dữ liệu server | TanStack Query | Cache, tải lại, trạng thái loading/lỗi; event WebSocket chỉ cần `invalidate` hoặc ghi vào cache |
| Trạng thái client | Zustand | Nhỏ gọn cho phiên đăng nhập, trạng thái kết nối, offer đang chờ |
| Form | React Hook Form + Zod | Kiểm tra dữ liệu phía client khớp ràng buộc server (ví dụ lat −90…90, mã 6 số) |
| Giao diện | Tailwind CSS 4 (token trong `src/index.css`), component tự viết trong `shared/ui`; thêm shadcn/ui (Radix) khi cần hộp thoại, menu, bảng ở khu quản trị | Sở hữu mã nguồn, dễ đổi theme; chưa kéo Radix khi chưa cần |
| Bản đồ | MapLibre GL JS + react-map-gl, style OpenFreeMap (dữ liệu OpenStreetMap) | Vector tile miễn phí, không cần khoá API, xoay / zoom mượt; xem [mục 6.1](#61-bản-đồ-tìm-địa-chỉ-và-tuyến-đường) |
| Realtime | WebSocket gốc của trình duyệt, bọc trong một lớp riêng | Giao thức đã tự định nghĩa (envelope, PING, AUTH); không cần STOMP hay socket.io |
| Kiểm thử | Vitest + Testing Library + MSW; Playwright cho luồng chính (`frontend/e2e`) | MSW giả API theo hợp đồng; Playwright chạy với backend thật ở local, không chạy trong CI |
| Chất lượng | ESLint + Prettier | Thêm job vào workflow CI hiện có |

Không dùng Redux (thừa so với nhu cầu) và không dùng Next.js (không có trang công khai cần SEO).

## 3. Kiến trúc tổng thể

**Một codebase Vite, ba ứng dụng theo tác nhân, mỗi ứng dụng một cổng (origin) riêng.** `vite --mode customer|driver|admin`
đọc `.env.<mode>` (`VITE_APP_AREA`) và chọn cổng, thư mục build; router của mỗi ứng dụng chỉ chứa route của khu vực mình
(cộng các trang dùng chung `/forgot-password`, `/verify/*`), nên bundle tài xế không chứa màn hình quản trị và ngược lại.
Cả ba dùng chung lớp API, lớp realtime và bộ component, và cùng gọi api-gateway :8080, tức cùng một hệ dữ liệu.

```
http://localhost:5173  /login, /register, /app/*   → khách hàng (ROLE_CUSTOMER)   bố cục di động
http://localhost:5174  /driver/login, /register, /driver/*  → tài xế (ROLE_DRIVER)  bố cục di động
http://localhost:5175  /admin/login, /admin/*      → nhân viên (REVIEWER, SUPPORT_STAFF, FINANCE_STAFF, ADMINISTRATOR)  bố cục máy tính
```

Vì sao ba cổng: `localStorage` gắn với origin (scheme + host + **port**). Khi cả ba khu vực chạy chung một origin, chúng
dùng chung một refresh token: đăng nhập tài xế ở một tab rồi tải lại tab khách hàng thì tab đó khôi phục phiên tài xế và
bị chuyển sang giao diện tài xế. Tách cổng thì mỗi ứng dụng có kho lưu trữ riêng (khóa `rhl.<area>.refreshToken`), ba
phiên chạy song song trong cùng trình duyệt mà không lẫn nhau. Liên kết sang ứng dụng khác (ví dụ "Bạn là tài xế?") là
URL đầy đủ tới cổng kia (`VITE_CUSTOMER_APP_URL`, `VITE_DRIVER_APP_URL`, `VITE_ADMIN_APP_URL`); phiên không đi theo.

Mỗi ứng dụng có trang đăng nhập riêng (`/login`, `/driver/login`, `/admin/login`) dùng chung một API. Sau khi đăng nhập, ứng dụng đọc `roles` từ `GET /api/v1/users/me`: tài khoản không thuộc khu vực của ứng dụng đó bị đăng xuất ngay và được chỉ tới đúng ứng dụng; nếu vẫn có phiên sai khu vực (ví dụ còn sót từ trước), route guard hiện trang "Sai ứng dụng" kèm nút đăng xuất chứ không chuyển sang khu vực khác. Ứng dụng khách hàng chỉ đăng ký khách hàng, ứng dụng tài xế chỉ đăng ký tài xế, trang nhân viên không có đăng ký; tài khoản nhiều vai trò chọn khu vực bằng trang đăng nhập mình dùng. Vào một trang của khu vực khi chưa đăng nhập thì chuyển tới trang đăng nhập của khu vực đó, kèm `?next=` (chỉ nhận đường dẫn trong cùng khu vực hoặc trang dùng chung như `/verify`). Route
guard chỉ để điều hướng cho tiện; quyền thật luôn do server quyết định (403 / 404).

Mọi khu vực dùng **toàn màn hình**. Khách và tài xế thiết kế mobile-first: trên điện thoại bản đồ tràn màn hình, bảng trượt từ cạnh dưới, thanh tab dưới trong tầm ngón cái. Từ 1024 px trở lên: thanh "mặt đường" màu nhựa đường ở trên (thương hiệu, các mục, người đang đăng nhập) với vạch kẻ vàng đứt quãng, bảng neo bên trái rộng 420 px và bản đồ chiếm phần còn lại; các trang danh sách nền trắng tràn màn hình với một cột nội dung dễ đọc. Khu vực quản trị dùng thanh bên (cùng vạch kẻ) + bảng dữ liệu tràn chiều ngang; trang chi tiết dàn thẻ thành hai cột trên màn rộng. Trang đăng nhập giữ dạng thẻ giữa nền.

## 4. Màn hình

### 4.1. Dùng chung (chưa đăng nhập)

| Route | Màn hình | API |
|---|---|---|
| `/login` | Đăng nhập khách hàng bằng email hoặc SĐT | `POST /auth/login` |
| `/driver/login` | Đăng nhập tài xế (link đăng ký sẵn vai trò tài xế) | `POST /auth/login` |
| `/admin/login` | Đăng nhập nhân viên (nền tối, không có đăng ký) | `POST /auth/login` |
| `/register` | Đăng ký, chọn Khách hàng hoặc Tài xế | `POST /auth/register` |
| `/forgot-password` | Nhập email/SĐT → nhập mã 6 số + mật khẩu mới | `POST /auth/password-reset`, `…/confirm` |
| `/verify/:channel` | Xác minh email / SĐT bằng mã, có đếm ngược gửi lại | `POST /users/me/contacts/{channel}/verification`, `…/confirm` |

Trang quên mật khẩu luôn hiện cùng một thông báo dù tài khoản có tồn tại hay không, đúng như server.

### 4.2. Khách hàng (`/app`)

Thanh điều hướng dưới: **Đặt xe · Hoạt động · Tài khoản**.

| Route | Màn hình | Nội dung chính | API / realtime |
|---|---|---|---|
| `/app` | Trang chủ đặt xe | Bản đồ toàn màn hình; tấm trượt dưới để chọn dịch vụ (Chở khách / Giao hàng), điểm đón, điểm đến | — |
| `/app/quote/:quoteId` | Báo giá | Tuyến trên bản đồ, quãng đường, thời gian, bảng tách giá, hệ số surge, đồng hồ hết hạn 5 phút; với Giao hàng có form người nhận, gói hàng và **tiền thu hộ** (không bắt buộc) | `POST /quotes` |
| `/app/trips/:id` | Chuyến đang chạy | Một màn hình đổi nội dung theo trạng thái (xem bảng dưới) | `GET /trips/{id}`, WebSocket |
| `/app/trips/:id/receipt` | Hoá đơn | Giá, trạng thái thanh toán, nút thử lại khi thanh toán lỗi, danh sách hoàn tiền | `GET /payments?tripId=`, `POST /payments/{id}/retry`, `GET /payments/{id}/refunds` |
| `/app/activity` | Lịch sử chuyến | Danh sách phân trang theo con trỏ `before` | `GET /trips` |
| `/app/activity/:id` | Chi tiết chuyến cũ | Thông tin chuyến + dòng thời gian trạng thái | `GET /trips/{id}`, `GET /trips/{id}/history` |
| `/app/account` | Tài khoản | Thông tin, trạng thái xác minh email / SĐT, đăng xuất | `GET /users/me`, `POST /auth/logout` |

Màn hình **Chuyến đang chạy** theo trạng thái:

| Trạng thái | Khách thấy | Hành động |
|---|---|---|
| `CREATED`, `MATCHING` | Hiệu ứng đang tìm tài xế, đếm tới hạn ghép | Huỷ (miễn phí) |
| `NO_DRIVER` | "Chưa tìm được tài xế" | Đặt lại (lấy báo giá mới) |
| `ACCEPTED`, `PICKING_UP` | Vị trí tài xế chạy trên bản đồ, **mã đón** hiện to | Huỷ; hiện phí huỷ trước khi xác nhận |
| `ARRIVED` | "Tài xế đã đến", mã đón nổi bật | Huỷ |
| `IN_TRIP` | Vị trí xe trên đường tới điểm đến; với Giao hàng hiện **mã giao** để gửi người nhận và số tiền thu hộ người nhận phải trả | — |
| `COMPLETED` | Tổng kết, chuyển sang hoá đơn; thẻ **đánh giá tài xế** (1–5 sao, nhận xét) | Xem hoá đơn; đánh giá (cũng có trên hoá đơn) |
| `CANCELLED` | Lý do, ai huỷ, phí huỷ nếu có | Đặt chuyến mới |

Trước khi huỷ, gọi `GET /trips/{id}/cancellation-fee?reason=` để hiện đúng số tiền sẽ bị thu.

### 4.3. Tài xế (`/driver`)

Thanh điều hướng dưới: **Trang chủ · Thu nhập · Hồ sơ**.

| Route | Màn hình | Nội dung chính | API / realtime |
|---|---|---|---|
| `/driver/onboarding` | Hoàn thiện hồ sơ | Các bước: thông tin cá nhân → xe → giấy tờ (kèm ảnh) → xác minh email → gửi duyệt. Danh sách "còn thiếu" lấy từ `missingRequirements` | `POST/PUT /drivers/me/profile`, `POST /drivers/me/vehicles`, `POST /drivers/me/documents/files`, `POST /drivers/me/documents`, `POST /drivers/me/profile/submit` |
| `/driver/review` | Trạng thái xét duyệt | `PENDING_REVIEW`, `REJECTED` (kèm lý do, nút sửa và gửi lại), `APPROVED` | `GET /drivers/me/profile` |
| `/driver` | Trang chủ | Bản đồ, công tắc Online / Offline lớn, chọn xe và loại dịch vụ, chỉ báo GPS và kết nối | `POST /drivers/me/availability/online|offline` |
| (lớp phủ) | Offer | Phủ toàn màn hình: điểm đón, khoảng cách tới điểm đón, loại dịch vụ, số tiền **thu hộ** nếu có, vòng đếm ngược 15 giây, **Nhận** / **Từ chối** | WebSocket `DRIVER_OFFER_CREATED`; `POST /offers/{id}/accept|decline` |
| `/driver/trips/:id` | Chuyến đang chạy | Một nút hành động chính theo trạng thái (bảng dưới), thông tin người nhận khi Giao hàng | `POST /trips/{id}/start-pickup|arrive|start|complete|cancel` |
| `/driver/activity` | Lịch sử chuyến | Như của khách | `GET /trips` |
| `/driver/profile` | Hồ sơ | Biểu đồ cột cước 8 tuần (tuần này cuối cùng), điểm đánh giá từ khách (trung bình, phân bố sao), xe, giấy tờ và hạn dùng, đăng xuất | `GET /drivers/me/profile`, `GET /trips/ratings/me`, `GET /trips/stats/me` |

Màn hình **Chuyến đang chạy** của tài xế:

| Trạng thái | Nút chính | Ghi chú |
|---|---|---|
| `ACCEPTED` | Bắt đầu đi đón | |
| `PICKING_UP` | Đã đến điểm đón | Server hiện chưa kiểm tra khoảng cách tới điểm đón; giao diện nên hỏi lại nếu tài xế còn ở xa |
| `ARRIVED` | Nhập **mã đón** → Bắt đầu chuyến | Bàn phím số; khách không ra thì huỷ với lý do `CUSTOMER_NO_SHOW` |
| `IN_TRIP` | Hoàn tất | Giao hàng phải nhập **mã giao** của người nhận; có thu hộ thì khung vàng hiện số tiền và nút chỉ bấm được sau khi tích **Đã thu đủ tiền** |
| `COMPLETED` | Đánh giá khách hàng | 1–5 sao và nhận xét, một lần, trong 7 ngày (`rhl.ratings.window`) |

Tài xế không bao giờ thấy mã đón / mã giao từ API; chỉ nhập mã do khách hoặc người nhận đọc.

Tài xế chưa được duyệt bị giữ ở `/driver/onboarding` hoặc `/driver/review`; không vào được trang chủ.

### 4.4. Nhân viên (`/admin`)

Thanh bên chỉ hiện các mục mà vai trò của người đăng nhập dùng được.

| Route | Màn hình | Vai trò | API |
|---|---|---|---|
| `/admin/overview` | Tổng quan: chọn 7 / 30 / 90 ngày; thẻ số (chuyến đã đặt, hoàn tất và cước, tỉ lệ huỷ; với Finance thêm tiền thu về và COD đang giữ), cột chồng chuyến hoàn tất mỗi ngày (chở khách / giao hàng), cột tiền thu mỗi ngày (Finance), cột theo giờ đặt, bảng tài xế chạy nhiều nhất. Biểu đồ SVG tự viết (`shared/ui/charts`), có tooltip khi rê / focus và nút **Xem bảng** | Support, Finance, Administrator | `GET /admin/trips/stats`, `GET /admin/payments/stats` |
| `/admin/drivers` | Hàng chờ duyệt, lọc theo trạng thái | Reviewer, Administrator | `GET /admin/drivers?status=` |
| `/admin/drivers/:id` | Hồ sơ đầy đủ, xem ảnh giấy tờ, lịch sử quyết định; Duyệt / Từ chối kèm lý do; Tạm khoá / Mở lại | Reviewer, Administrator | `GET /admin/drivers/{id}`, `…/documents/{docId}/file`, `POST …/decisions`, `…/suspend`, `…/reinstate` |
| `/admin/trips` | Tra cứu chuyến | Support, Administrator | `GET /admin/trips` |
| `/admin/trips/:id` | Chi tiết chuyến, lịch sử trạng thái, bằng chứng giao, số lần nhập sai mã | Support, Administrator | `GET /admin/trips/{id}` |
| `/admin/ratings` | Tài xế bị khách đánh giá thấp (lọc điểm trung bình tối đa, số lượt tối thiểu), dẫn sang hồ sơ để tạm khoá; chi tiết chuyến hiện cả hai đánh giá | Support, Administrator | `GET /admin/trips/ratings/drivers?maxAverage=&minCount=` |
| `/admin/cod` | Đối soát COD: thẻ tiền từng tài xế đang giữ (bấm để lọc), bảng các khoản thu hộ lọc Chưa nộp / Đã nộp, nút **Đã nộp** mở hộp ghi chú (audit) | Finance, Administrator | `GET /admin/trips/cod`, `…/outstanding`, `POST …/{tripId}/remit` |
| `/admin/payments` | Danh sách thanh toán, các lần thử, tạo hoàn tiền | Finance, Administrator | `GET /admin/payments`, `…/{id}/attempts`, `POST …/{id}/refunds` |
| `/admin/pricing` | Bảng giá theo phiên bản, thêm phiên bản mới | Administrator | `GET/POST /admin/pricing/rules` |
| `/admin/users` | Tìm người dùng theo tên, email, số điện thoại hoặc mã; lọc vai trò, trạng thái | Administrator | `GET /admin/users?q=&role=&status=` |
| `/admin/users/:id` | Thông tin, xác minh liên hệ, hồ sơ tài xế (nếu có); đổi vai trò, khoá / mở tài khoản | Administrator | `GET /admin/users/{id}`, `PUT …/roles`, `…/status` |

Quyết định duyệt gửi kèm `profileVersion` đang xem; nếu server trả 409 thì báo "hồ sơ vừa thay đổi" và
tải lại. Hoàn tiền luôn qua hộp thoại xác nhận có nhập lý do.

## 5. Xác thực và phiên

- **Access token** (sống 15 phút) chỉ giữ trong bộ nhớ. **Refresh token** lưu trong `localStorage` để giữ
  đăng nhập qua lần tải lại trang; đây là đánh đổi có chủ ý, cần CSP chặt và không chèn HTML thô để giảm rủi ro XSS.
- Refresh token **xoay vòng và phát hiện dùng lại**: mọi lần làm mới phải đi qua một promise dùng chung
  (single-flight). Tải lại trang giữa lúc đang làm mới thì câu trả lời bị mất, nên server nhận lại token vừa xoay
  trong `rhl.jwt.refresh-reuse-leeway` (30 giây) kể từ lần đổi gần nhất, miễn là phiên còn mở; quá hạn đó thì thu hồi cả phiên.
- Chỉ kết thúc phiên khi server từ chối refresh token (401/400). Lỗi tạm thời (mất mạng, 429, 5xx) thì giữ token; lúc mở
  trang, ứng dụng thử lại vài lần rồi mới về trang đăng nhập.
- Làm mới chủ động khi token còn dưới 2 phút, và làm mới + gửi lại một lần khi gặp 401.
- Có token mới thì gửi `AUTH { accessToken }` lên WebSocket đang mở (server trả `AUTH_REFRESHED`).
- Đăng xuất: `POST /auth/logout` kèm refresh token, xoá cache TanStack Query, đóng WebSocket.

## 6. Realtime

Một kết nối WebSocket cho mỗi phiên đăng nhập, quản lý trong `shared/realtime`:

| Việc | Cách làm |
|---|---|
| Kết nối | `ws://…/ws?access_token=<token>`; chờ `SESSION_READY` |
| Giữ kết nối | Gửi `PING` theo `heartbeatIntervalSeconds` server trả về (hiện 15 giây; quá 45 giây im lặng thì bị đóng mã 4408) |
| Mất kết nối | Kết nối lại với backoff 1 → 2 → 5 → 10 giây; mã **4401** thì làm mới token trước |
| Đồng bộ lại | Sau mỗi lần kết nối lại: gọi `GET /trips/{id}` lấy snapshot, rồi `SUBSCRIBE_TRIP` |
| Bỏ bản tin cũ | Bỏ event có `aggregateVersion` ≤ `version` của snapshot đang giữ |
| Đẩy vào UI | Event chuyến → ghi vào cache TanStack Query của chuyến đó; offer → store Zustand |

Banner "Mất kết nối, đang thử lại…" hiện ở mọi màn hình khi socket không mở (README §11.5).

**Vị trí tài xế.** Khi online, ứng dụng tài xế dùng `navigator.geolocation.watchPosition` và gửi
`DRIVER_LOCATION_UPDATED` qua WebSocket mỗi 3 giây, `sequence` tăng dần. Server từ chối bản tin cách nhau
dưới 1 giây, và ghép chuyến chỉ dùng vị trí mới hơn 30 giây, nên tab phải mở và có quyền vị trí; mất quyền
hoặc GPS yếu phải báo rõ trên màn hình. Trình duyệt chỉ cấp Geolocation trên HTTPS hoặc `localhost`.

**Vị trí hiển thị cho khách.** Sau `SUBSCRIBE_TRIP`, khách nhận `TRIP_DRIVER_LOCATION`; marker trên bản đồ
được nội suy giữa hai bản tin để xe chạy mượt thay vì nhảy.

### 6.1. Bản đồ, tìm địa chỉ và tuyến đường

Toàn bộ dùng dịch vụ miễn phí, không cần khoá API (TBD-02). Mỗi dịch vụ đi qua một hàm trong `shared/map`
và URL lấy từ biến môi trường, nên đổi nhà cung cấp chỉ sửa một chỗ.

| Việc | Dịch vụ | Cách gọi |
|---|---|---|
| Nền bản đồ | Style OpenFreeMap `https://tiles.openfreemap.org/styles/liberty` cho MapLibre | Một instance bản đồ cho mỗi màn hình; luôn hiện dòng ghi nguồn "© OpenStreetMap contributors" |
| Gợi ý địa chỉ khi gõ | Photon `https://photon.komoot.io/api` | Debounce 300 ms, tối thiểu 3 ký tự, `lang=default`, giới hạn `bbox` Việt Nam, ưu tiên quanh vị trí hiện tại (`lat`/`lon`); cache theo chuỗi đã gõ; huỷ request cũ bằng `AbortController` |
| Toạ độ → địa chỉ | Nominatim `https://nominatim.openstreetmap.org/reverse` | Chỉ gọi khi thả / kéo xong ghim, tối đa 1 request/giây (chính sách Nominatim), không dùng cho gợi ý khi gõ |
| Tuyến đường | Không gọi từ trình duyệt: báo giá đã có `routePolyline` do pricing-service lấy từ OSRM | Giải mã polyline độ chính xác 6 (`decodePolyline6`) rồi vẽ thành lớp line; `routeSource = ESTIMATE` (OSRM tắt hoặc lỗi) thì không có `routePolyline`, vẽ đường thẳng nét đứt |
| Tuyến đường của tài xế | Không gọi từ trình duyệt: `GET /api/v1/routes?fromLatitude=&fromLongitude=&toLatitude=&toLongitude=` của pricing-service (cùng nguồn OSRM, có ước tính dự phòng), vì tài xế không đọc được báo giá của khách | Một lần cho mỗi chặng: đi đón (từ vị trí xe lúc bắt đầu chặng) và chở khách (điểm đón → điểm đến); không hỏi lại khi xe di chuyển. Xe giả lập chạy theo các điểm của tuyến này thay vì đường thẳng |

Không gọi lại định tuyến khi tài xế di chuyển: chỉ nội suy marker giữa các bản tin vị trí. Địa chỉ chữ chỉ để
hiển thị; server tính giá theo toạ độ.

## 7. Xử lý lỗi và trạng thái

Mọi phản hồi dùng envelope `{ code, message, data, correlationId, details }`. Lớp API ném một `ApiError`
có `status`, `code`, `details`; giao diện ánh xạ theo `code`, không hiện `message` nội bộ nguyên văn.

| Mã | Giao diện làm gì |
|---|---|
| `VALIDATION_ERROR` | Gắn `details[].field` vào đúng ô nhập |
| `AUTHENTICATION_REQUIRED` | Làm mới token; thất bại thì về trang đăng nhập |
| `ACCESS_DENIED`, `RESOURCE_NOT_FOUND` | Trang "không tìm thấy" (server cố ý không phân biệt hai trường hợp) |
| `QUOTE_EXPIRED` | "Báo giá đã hết hạn" + nút lấy báo giá mới |
| `OFFER_EXPIRED` | Đóng lớp phủ offer, báo "Offer đã hết hạn" |
| `INVALID_TRIP_STATE`, `DRIVER_ALREADY_ASSIGNED` | Tải lại snapshot chuyến rồi hiện trạng thái mới |
| `BUSINESS_RULE_VIOLATION` | Hiện thông báo kèm việc cần làm tiếp (ví dụ sai mã đón) |
| `RATE_LIMIT_EXCEEDED` | "Thao tác quá nhanh, thử lại sau ít giây" |
| `DEPENDENCY_UNAVAILABLE` | "Hệ thống đang bận", nút thử lại |

Quy tắc chung:

- Nút gửi bị khoá trong lúc request đang chạy (chống bấm lặp).
- `POST /trips` luôn kèm `Idempotency-Key` sinh một lần cho mỗi lần bấm đặt; thử lại do lỗi mạng dùng lại đúng khoá đó.
- Client không tự tính giá, không tự đổi trạng thái chuyến; chỉ hiển thị cái server trả.
- Mỗi màn hình có đủ ba trạng thái: đang tải (skeleton), rỗng, lỗi có nút thử lại.

## 8. Cấu trúc thư mục

Đặt trong `frontend/` ở gốc repo.

```
frontend/
├── index.html
├── vite.config.ts
├── src/
│   ├── main.tsx
│   ├── app/                  # router, providers (Query, theme), route guard, bố cục theo vai trò
│   ├── shared/
│   │   ├── api/              # client fetch, ApiError, làm mới token single-flight, kiểu dữ liệu theo contracts/
│   │   ├── auth/             # store phiên, hook useSession, đăng nhập / đăng xuất
│   │   ├── realtime/         # lớp WebSocket, heartbeat, kết nối lại, hook useTripChannel
│   │   ├── map/              # MapView, marker, nội suy vị trí, geocoder (Photon / Nominatim), decodePolyline6
│   │   ├── ui/               # Button, Sheet, Money, Plate (mã đón / mã giao), icon; sau này StatusBadge
│   │   └── lib/              # định dạng tiền, ngày giờ, toạ độ
│   └── features/
│       ├── auth/             # đăng nhập, đăng ký, quên mật khẩu, xác minh
│       ├── customer/         # booking, quote, trip, receipt, activity, account
│       ├── driver/           # onboarding, home, offer, trip, earnings, profile
│       └── admin/            # drivers, trips, payments, pricing, users
└── e2e/                      # Playwright, chạy với stack local (npm run e2e)
```

Mỗi thư mục trong `features/` tự chứa trang, component, hook truy vấn và test của nó; `features` được
import từ `shared`, không import chéo lẫn nhau.

Biến môi trường: `VITE_API_URL` (mặc định `http://localhost:8080`), `VITE_WS_URL` (mặc định
`ws://localhost:8085/ws`), `VITE_MAP_STYLE_URL` (mặc định style OpenFreeMap Liberty), `VITE_GEOCODER_URL`
(mặc định `https://photon.komoot.io`), `VITE_REVERSE_GEOCODER_URL` (mặc định
`https://nominatim.openstreetmap.org`), `VITE_CUSTOMER_APP_URL` / `VITE_DRIVER_APP_URL` / `VITE_ADMIN_APP_URL` (mặc định
`http://localhost:5173` / `5174` / `5175`). `VITE_APP_AREA` do `.env.<mode>` đặt, không đặt tay. Cả ba cổng đều nằm trong
CORS `http://localhost:*` của gateway.

Chạy local (Node 24.15+, xem `frontend/.nvmrc`):

```bash
cd frontend
npm ci
npm run dev        # cả ba ứng dụng: khách :5173, tài xế :5174, nhân viên :5175; gọi api-gateway :8080
npm run dev:driver # hoặc chỉ một ứng dụng (dev:customer, dev:driver, dev:admin)
npm test           # Vitest + Testing Library + MSW
npm run lint && npm run typecheck && npm run build   # dist/customer, dist/driver, dist/admin
```

Phiên bản thư viện ghim chính xác trong `package.json`, chọn bản ổn định đã phát hành ít nhất hai tuần;
Dependabot đề xuất bản mới theo nhóm với cùng độ trễ. TypeScript dùng nhánh 6.0 vì typescript-eslint chưa
hỗ trợ 7.0.

## 9. Hệ thống giao diện

| Thành phần | Quy ước |
|---|---|
| Màu chủ đạo | Lấy từ đường phố, mỗi màu một vai trò: vàng biển báo `#F5C518` (nút chính, đang tìm, điểm đón), xanh chỉ dẫn `#1C4E9E` (tuyến, đang chạy, liên kết), nhựa đường `#2B2E33` (chữ, điểm đến), bê tông `#E7E9E4` (nền bản đồ), đỏ biển cấm `#C3352B` (huỷ, lỗi), đèn xanh `#1E7A4C` (hoàn tất). Chế độ tối theo hệ điều hành: chưa làm |
| Màu trạng thái | Đang tìm / đang xử lý: vàng hổ phách · đang chạy: xanh dương · hoàn tất: xanh lá · huỷ / lỗi: đỏ · không có tài xế: xám |
| Chữ | Be Vietnam Pro cho mọi chữ (thiết kế cho tiếng Việt); Barlow Condensed chỉ cho số đọc từ xa: giá, mã đón, mã giao. Mã hiển thị trong khung biển số (`Plate`). Font tự host qua `@fontsource`, không gọi Google Fonts |
| Vùng chạm | Tối thiểu 44 × 44 px; nút chính rộng hết chiều ngang ở cạnh dưới |
| Tiền | `38.000 ₫`, luôn qua component `Money` |
| Thời gian | Giờ địa phương; đếm ngược dùng component `Countdown` (báo giá, offer, hạn ghép) |
| Truy cập | Tương phản đạt AA, điều hướng được bằng bàn phím ở khu vực quản trị, không chỉ dùng màu để báo trạng thái |

`StatusBadge` là nguồn duy nhất ánh xạ `TripStatus`, `ReviewStatus`, trạng thái thanh toán sang nhãn tiếng
Việt và màu, để ba khu vực hiển thị thống nhất.

## 10. Khoảng trống phía backend

Những thứ giao diện cần mà API hiện chưa có. Mỗi mục cần quyết định: bổ sung backend, hay giao diện tạm đi vòng.

| Thiếu | Ảnh hưởng | Cách đi vòng tạm thời |
|---|---|---|
| Tìm địa chỉ / geocoding | Backend không có API tìm địa chỉ | Gọi Photon / Nominatim thẳng từ client ([mục 6.1](#61-bản-đồ-tìm-địa-chỉ-và-tuyến-đường)); thả ghim khi không tìm thấy |
| Thông tin tài xế cho khách | Chuyến chỉ trả `driverId`; không có tên, biển số, loại xe | Hiện "Tài xế đã nhận chuyến" không kèm chi tiết |
| Cập nhật hồ sơ người dùng | Chỉ có `GET /users/me` | Trang tài khoản chỉ đọc |
| Chọn phương thức thanh toán | Thanh toán chạy tự động qua sandbox sau khi hoàn tất | Hoá đơn chỉ hiển thị kết quả |
| Thông báo đẩy | Offer chỉ tới khi tab đang mở | Âm báo + rung trong tab; ghi rõ giới hạn này |
| Đánh giá chuyến | Chưa có | Bỏ qua ở phiên bản đầu |
| Trạng thái rảnh / bận của tài xế qua WebSocket | `DriverAvailabilityChanged` không được đẩy tới tài xế | Đọc lại `GET /drivers/me/profile` 1,5 giây sau mỗi event offer / chuyến (user-service nhận thay đổi qua Kafka) |
| Chuyến đang chạy của tài xế | Không có API riêng | Lấy chuyến mới nhất chưa kết thúc trong `GET /trips?limit=5` |
| Kết quả duyệt hồ sơ qua WebSocket | Không có event đẩy tới tài xế | Trang xét duyệt đọc lại hồ sơ 30 giây một lần |
| Danh sách còn thiếu của hồ sơ | `missingRequirements` là câu tiếng Anh | Dịch các mẫu đã biết (`… is missing`, `… has expired`, xe, xác minh liên hệ); câu lạ giữ nguyên |
| Tài xế đã duyệt thay giấy tờ | Server chỉ cho sửa khi hồ sơ ở `DRAFT` / `REJECTED` | Trang hồ sơ chỉ đọc, cảnh báo giấy tờ sắp hết hạn và hướng dẫn liên hệ tổng đài |
| Lý do sai mã | Sai mã, thiếu mã và bị khoá mã đều là `BUSINESS_RULE_VIOLATION` | Phân biệt theo `message` (tiếng Anh, cố định) để hiện đúng câu |

## 11. Thứ tự triển khai

| Giai đoạn | Nội dung | Kết quả kiểm chứng được |
|---|---|---|
| 1. Nền tảng | Khởi tạo dự án, lớp API, phiên đăng nhập, lớp realtime, bố cục ba khu vực, CI | Đăng nhập được, WebSocket nhận `SESSION_READY`. **Đã xong** (lớp realtime `shared/realtime`: PING, AUTH gia hạn token, kết nối lại có backoff, đăng ký lại chuyến, bỏ bản tin trùng, báo mất kết nối) |
| 2. Khách hàng | Đặt xe → báo giá → chuyến đang chạy → hoá đơn → lịch sử | Đi hết UC-02, UC-03, UC-04 với tài xế bấm từ trang test hiện có. **Đã có:** đặt xe, báo giá, đặt chuyến (đồng ý surge, form giao hàng, Idempotency-Key), màn chuyến đang chạy theo trạng thái (mã đón / mã giao, vị trí tài xế nội suy, huỷ có xem trước phí), hoá đơn (bảng tách giá, trạng thái thanh toán, thanh toán lại, hoàn tiền, tự cập nhật qua realtime), lịch sử chuyến phân trang và chi tiết chuyến có dòng thời gian. **Còn lại:** trang tài khoản chỉ đọc đã có từ trước; giai đoạn 2 coi như xong |
| 3. Tài xế | Onboarding → online → offer → chạy chuyến | Đi hết UC-01, UC-04, UC-05, UC-06 bằng hai tab. **Đã có:** trang chủ tài xế (chọn xe và dịch vụ, bật / tắt online, chỉ báo GPS), gửi vị trí 3 giây một lần qua WebSocket (REST khi socket chưa mở), vị trí giả lập để thử trên máy bàn (bấm bản đồ, xe chạy dưới 70 m/s, giữ qua lần tải lại trang), lớp phủ offer (đếm ngược, Nhận / Từ chối, âm báo), màn chuyến đang chạy (một nút theo trạng thái, mã đón / mã giao, thông tin người nhận, hỏi lại khi báo đến điểm đón hoặc hoàn tất mà còn cách quá 200 m (trip-service ghi nơi hoàn tất, trang chi tiết chuyến của nhân viên cảnh báo khi xa điểm đến), huỷ với lý do). Phần 2: trang đăng ký `/register` cho cả khách và tài xế, onboarding một trang năm bước (thông tin, xe, giấy tờ kèm ảnh / PDF tuỳ chọn, xác minh email hoặc SĐT, gửi duyệt; danh sách còn thiếu dịch từ `missingRequirements`), trang xét duyệt (chờ duyệt tự cập nhật 30 giây một lần, bị từ chối có lý do và nút sửa), lịch sử chuyến, hồ sơ (xe, giấy tờ, cảnh báo sắp hết hạn), thanh điều hướng dưới. Tài xế chưa được duyệt chỉ vào được onboarding và trang xét duyệt. Quên mật khẩu ở `/forgot-password`; xác minh email / SĐT ở `/verify/:channel` cho mọi vai trò (link "Xác minh" từ trang tài khoản khách và hồ sơ tài xế, dùng chung component với bước onboarding). Giai đoạn 3 xong |
| 4. Quản trị | Duyệt hồ sơ → chuyến → thanh toán → bảng giá | Thay được các request admin trong collection Postman. **Phần 1 đã có:** bố cục máy tính với thanh bên chỉ hiện mục vai trò dùng được (mục không có quyền hiện thông báo thay vì gọi API), hàng chờ duyệt theo trạng thái (phân trang), trang hồ sơ tài xế (xe, giấy tờ đủ số, xem ảnh giấy tờ, danh sách còn thiếu, lịch sử quyết định; Duyệt / Yêu cầu bổ sung / Từ chối gửi kèm `profileVersion`, 409 thì tải lại và báo; Tạm khoá / Mở lại; không tự quyết hồ sơ của chính mình), tra cứu chuyến (lọc trạng thái, dịch vụ, mã khách, mã tài xế, khoảng ngày; bộ lọc nằm trên địa chỉ; mở nhanh theo mã chuyến), chi tiết chuyến (người tham gia, giá, giao hàng và bằng chứng giao, diễn biến, offer, cảnh báo mã bị khoá; huỷ ngoại lệ với ghi chú ≥ 10 ký tự). PDF giấy tờ chỉ cho tải về, ảnh xem ngay. **Phần 2 đã có:** danh sách thanh toán theo trạng thái, chi tiết thanh toán (các lần thu, các lần hoàn kèm ghi chú nội bộ, hoàn tiền một phần hoặc toàn bộ với `Idempotency-Key` sinh một lần cho mỗi hộp thoại, không cho vượt số còn hoàn được), bảng giá theo khu vực và dịch vụ (đang áp dụng / sắp áp dụng / đã thay; thêm phiên bản điền sẵn giá cũ, chỉ nhận thời điểm trong tương lai), người dùng tra theo mã (thay cả bộ vai trò, tạm khoá / vô hiệu hoá / mở lại kèm lý do; không tự đổi tài khoản của mình). Trang chuyến hiện các khoản thu cho Finance, trang hồ sơ tài xế có liên kết sang ví và tài khoản. Giai đoạn 4 coi như xong |
| 5. Hoàn thiện | Trạng thái mất kết nối / GPS yếu, Playwright cho luồng chính, tối ưu bundle | UC-07, UC-08. **Đã có:** banner phân biệt mất mạng và mất kết nối realtime, có mạng lại thì kết nối lại ngay (không chờ backoff), khu quản trị cũng báo mất mạng; GPS gửi đúng thời điểm đo, hỏi lại GPS khi vị trí cũ hơn 10 giây, quá 30 giây thì báo "Mất tín hiệu GPS" và ngừng gửi (trước đây gửi lại vị trí cũ với giờ mới), lỗi GPS tạm thời không còn chuyển sang vị trí giả lập; form dùng `zod/mini` (chunk kiểm tra form 120 → 55 KB), bản đồ chỉ tải trên trang có bản đồ; Playwright `frontend/e2e/` (`npm run e2e`, chạy với stack local, xem `frontend/e2e/README.md`): chuyến trọn vẹn, UC-07, UC-08, khu quản trị |

Trang `tools/test-console` giữ lại làm công cụ đóng vai phía bên kia trong lúc từng khu vực chưa xong.
