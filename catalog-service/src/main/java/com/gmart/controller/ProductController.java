package com.gmart.controller;

import com.gmart.dto.ApiResponse;
import com.gmart.dto.PageResponse;
import com.gmart.entity.Product;
import com.gmart.security.CurrentUser;
import com.gmart.security.Roles;
import com.gmart.service.ProductImportService;
import com.gmart.service.ProductService;
import com.gmart.web.BusinessException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/products")
public class ProductController {

    private final ProductService productService;
    private final ProductImportService importService;

    public ProductController(ProductService productService, ProductImportService importService) {
        this.productService = productService;
        this.importService = importService;
    }

    /** Customers: products of active stores; filter by store, category or search text. */
    @GetMapping
    public ResponseEntity<ApiResponse<List<Product>>> list(@RequestParam(required = false) Integer storeId,
                                                           @RequestParam(required = false) String category,
                                                           @RequestParam(required = false) String search) {
        List<Product> products = search != null && !search.isBlank()
                ? productService.search(storeId, search.trim())
                : productService.visible(storeId, category == null ? null : category.trim());
        return ResponseEntity.ok(ApiResponse.success("Products retrieved", products));
    }

    /** Customers: paginated catalog list with server-side filters and sorting. */
    @GetMapping("/paged")
    public ResponseEntity<ApiResponse<PageResponse<Product>>> listPaged(
            @RequestParam(required = false) Integer storeId,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "false") boolean inStock,
            @RequestParam(defaultValue = "id_asc") String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "24") int size) {
        return ResponseEntity.ok(ApiResponse.success("Products retrieved",
                productService.visiblePaged(storeId, category, search, inStock, sort, page, size)));
    }

    @GetMapping("/{id:\\d+}")
    public ResponseEntity<ApiResponse<Product>> get(@PathVariable Integer id) {
        return ResponseEntity.ok(ApiResponse.success("Product retrieved", productService.visibleProduct(id)));
    }

    /** Store console: all of the store's products (owner/staff: own store; super admin: ?storeId=). */
    @GetMapping("/manage")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<List<Product>>> manage(Authentication auth, @RequestParam(required = false) Integer storeId) {
        return ResponseEntity.ok(ApiResponse.success("Products", productService.manageList(CurrentUser.of(auth), storeId)));
    }

    @GetMapping("/manage/paged")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<PageResponse<Product>>> managePaged(
            Authentication auth,
            @RequestParam(required = false) Integer storeId,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "false") boolean lowStockOnly,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ResponseEntity.ok(ApiResponse.success("Products",
                productService.managePaged(CurrentUser.of(auth), storeId, search, lowStockOnly, page, size)));
    }

    @PostMapping
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<Product>> create(Authentication auth, @RequestBody Product product) {
        return ResponseEntity.ok(ApiResponse.success("Product created", productService.create(CurrentUser.of(auth), product)));
    }

    /** Many products from a CSV file. Without {@code confirm} it only reports what would be added and any mistakes. */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<ProductImportService.Result>> importCsv(Authentication auth,
                                                                              @RequestParam("file") MultipartFile file,
                                                                              @RequestParam(defaultValue = "false") boolean confirm,
                                                                              @RequestParam(required = false) Integer storeId) {
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException e) {
            throw new BusinessException("Could not read the file");
        }
        return ResponseEntity.ok(confirm
                ? ApiResponse.success("Products added", importService.add(CurrentUser.of(auth), storeId, bytes))
                : ApiResponse.success("File checked", importService.check(CurrentUser.of(auth), storeId, bytes)));
    }

    @PutMapping("/{id}")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<Product>> update(Authentication auth, @PathVariable Integer id, @RequestBody Product product) {
        return ResponseEntity.ok(ApiResponse.success("Product updated", productService.update(CurrentUser.of(auth), id, product)));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize(Roles.CAN_MANAGE_STORE)
    public ResponseEntity<ApiResponse<Void>> delete(Authentication auth, @PathVariable Integer id) {
        productService.delete(CurrentUser.of(auth), id);
        return ResponseEntity.ok(ApiResponse.success("Product deleted"));
    }
}
