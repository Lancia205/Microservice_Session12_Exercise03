package com.example.productservice.service;

import com.example.productservice.entity.Product;
import com.example.productservice.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.transaction.annotation.Transactional;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class ProductService {

    private final ProductRepository productRepository;
    private final RedissonClient redissonClient;

    // Lấy sản phẩm: ưu tiên Redis, nếu chưa có thì đọc Database
    @Cacheable(value = "products", key = "#id")
    public Product getProductById(Long id) {
        System.out.println(">>> Đang truy vấn PostgreSQL...");
        return productRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy sản phẩm!"));
    }

    // Thêm sản phẩm
    public Product createProduct(Product product) {
        return productRepository.save(product);
    }

    // Cập nhật sản phẩm và xóa cache cũ
    @CacheEvict(value = "products", key = "#id")
    public Product updateProduct(Long id, Product newProduct) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Không tìm thấy sản phẩm!"));

        product.setName(newProduct.getName());
        product.setDescription(newProduct.getDescription());
        product.setPrice(newProduct.getPrice());
        product.setImageUrl(newProduct.getImageUrl());

        return productRepository.save(product);
    }
    @Transactional
    public String purchaseProduct(Long id, Integer quantity) {

        String lockKey = "lock:product:" + id;
        RLock lock = redissonClient.getLock(lockKey);

        try {
            // Chờ tối đa 5 giây để lấy khóa
            boolean isLocked = lock.tryLock(5, 10, TimeUnit.SECONDS);

            if (!isLocked) {
                return "Không thể xử lý yêu cầu, vui lòng thử lại!";
            }

            // Lấy sản phẩm và kiểm tra tồn kho
            Product product = productRepository.findById(id)
                    .orElseThrow(() ->
                            new RuntimeException("Không tìm thấy sản phẩm!"));

            if (product.getQuantity() < quantity) {
                return "Sản phẩm đã hết hàng!";
            }

            // Trừ số lượng tồn kho
            product.setQuantity(product.getQuantity() - quantity);
            productRepository.save(product);

            return "Mua hàng thành công! Số lượng còn lại: "
                    + product.getQuantity();

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "Giao dịch bị gián đoạn!";

        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
