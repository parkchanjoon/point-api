package com.example.point.service;

import com.example.point.domain.entity.PointWallet;
import com.example.point.domain.repository.PointLotRepository;
import com.example.point.domain.repository.PointUsageRepository;
import com.example.point.domain.repository.PointWalletRepository;
import com.example.point.dto.response.BalanceResponse;
import com.example.point.dto.response.EarnResponse;
import com.example.point.dto.response.UseResponse;
import com.example.point.exception.PointException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class WalletService {

    private final PointWalletRepository walletRepository;
    private final PointLotRepository lotRepository;
    private final PointUsageRepository usageRepository;

    @Transactional
    public BalanceResponse createWallet(String userId) {
        if (walletRepository.findByUserId(userId).isPresent()) {
            throw new PointException("이미 존재하는 사용자입니다: " + userId, HttpStatus.CONFLICT);
        }
        PointWallet wallet = walletRepository.save(PointWallet.create(userId));
        return new BalanceResponse(wallet.getUserId(), wallet.getTotalBalance());
    }

    @Transactional(readOnly = true)
    public BalanceResponse getBalance(String userId) {
        PointWallet wallet = walletRepository.findByUserId(userId)
                .orElseThrow(() -> new PointException("존재하지 않는 사용자입니다: " + userId, HttpStatus.NOT_FOUND));
        return new BalanceResponse(wallet.getUserId(), wallet.getTotalBalance());
    }

    @Transactional(readOnly = true)
    public Page<EarnResponse> getLots(String userId, Pageable pageable) {
        return lotRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(EarnResponse::from);
    }

    @Transactional(readOnly = true)
    public Page<UseResponse> getUsages(String userId, Pageable pageable) {
        return usageRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
                .map(UseResponse::from);
    }

    @Transactional(readOnly = true)
    public UseResponse getUsageDetail(String usageKey) {
        return usageRepository.findByUsageKeyWithDetails(usageKey)
                .map(UseResponse::from)
                .orElseThrow(() -> new PointException("존재하지 않는 usageKey입니다: " + usageKey, HttpStatus.NOT_FOUND));
    }
}
